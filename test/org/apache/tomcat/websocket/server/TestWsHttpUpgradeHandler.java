/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.tomcat.websocket.server;

import java.net.URI;
import java.util.List;

import jakarta.servlet.ServletContextEvent;
import jakarta.websocket.ClientEndpointConfig;
import jakarta.websocket.CloseReason.CloseCodes;
import jakarta.websocket.ContainerProvider;
import jakarta.websocket.Encoder;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.OnMessage;
import jakarta.websocket.Session;
import jakarta.websocket.server.ServerEndpoint;
import jakarta.websocket.server.ServerEndpointConfig;

import org.junit.Assert;
import org.junit.Test;

import org.apache.tomcat.websocket.TesterEchoServer;
import org.apache.tomcat.websocket.TesterInstanceManager;
import org.apache.tomcat.websocket.WebSocketBaseTest;
import org.apache.tomcat.websocket.WsWebSocketContainer;

/*
 * Tests that the instances (end points and encoders) obtained from the instance manager for a WebSocket session are
 * returned to the instance manager when the session ends, including when the connection could not be established.
 */
public class TestWsHttpUpgradeHandler extends WebSocketBaseTest {

    private static final String PATH = "/test";

    // Static because it is simpler than trying to inject it into the configuration
    private static volatile TesterInstanceManager instanceManager;


    @Test
    public void testOnOpenFailureReleasesInstances() throws Exception {
        doTestReleasesInstances(OnOpenFailConfig.class, OnOpenFailEndpoint.class);
    }


    @Test
    public void testOnOpenAndOnErrorFailureReleasesInstances() throws Exception {
        doTestReleasesInstances(OnOpenAndOnErrorFailConfig.class, OnOpenAndOnErrorFailEndpoint.class);
    }


    private void doTestReleasesInstances(Class<? extends WsContextListener> configClass, Class<?> endpointClass)
            throws Exception {
        instanceManager = new TesterInstanceManager();
        startServer(configClass);

        TesterWsClient client = new TesterWsClient("localhost", getPort());
        try {
            client.httpUpgrade(PATH);

            // The connection could not be established so the end point and the encoder must be released
            Assert.assertEquals(0, instanceManager.awaitNoLiveInstances(endpointClass));
            Assert.assertEquals(0, instanceManager.awaitNoLiveInstances(Encoder.class));
            Assert.assertEquals(1, instanceManager.getDestroyedCount(endpointClass));
            Assert.assertEquals(1, instanceManager.getDestroyedCount(Encoder.class));
            instanceManager.assertNoUnknownDestroyed();
        } finally {
            client.closeSocket();
        }
    }


    @Test
    public void testPojoEndpointReleasedOnClose() throws Exception {
        instanceManager = new TesterInstanceManager();
        startServer(PojoConfig.class);

        TesterWsClient client = new TesterWsClient("localhost", getPort());
        try {
            client.httpUpgrade(PATH);
            client.sendCloseFrame(CloseCodes.NORMAL_CLOSURE);

            // The instance manager registered the POJO, not the wrapper, so it is the POJO that must be released
            Assert.assertEquals(0, instanceManager.awaitNoLiveInstances(PojoEndpoint.class));
            Assert.assertEquals(0, instanceManager.awaitNoLiveInstances(Encoder.class));
            Assert.assertEquals(1, instanceManager.getDestroyedCount(PojoEndpoint.class));
            instanceManager.assertNoUnknownDestroyed();
        } finally {
            client.closeSocket();
        }
    }


    @Test
    public void testClientConnectionFailureReleasesInstances() throws Exception {
        startServer(TesterEchoServer.Config.class);

        TesterInstanceManager clientInstanceManager = new TesterInstanceManager();
        WsWebSocketContainer wsContainer = (WsWebSocketContainer) ContainerProvider.getWebSocketContainer();
        clientInstanceManager.install(wsContainer);
        // Triggers a failure when creating the frame used to read from the connection, after the session (and its end
        // point and encoders) has been created. The text buffer size is only used once the session has been created.
        wsContainer.setDefaultMaxTextMessageBufferSize(-1);

        ClientEndpointConfig cec = ClientEndpointConfig.Builder.create().encoders(List.of(TesterEncoder.class)).build();
        try {
            wsContainer.connectToServer(TesterClientEndpoint.class, cec,
                    new URI("ws://localhost:" + getPort() + TesterEchoServer.Config.PATH_BASIC));
            Assert.fail("The connection should have failed");
        } catch (IllegalArgumentException expected) {
            // Expected
        }

        Assert.assertEquals(1, clientInstanceManager.getDestroyedCount(TesterClientEndpoint.class));
        Assert.assertEquals(0, clientInstanceManager.getLiveCount(TesterClientEndpoint.class));
        Assert.assertEquals(1, clientInstanceManager.getDestroyedCount(Encoder.class));
        Assert.assertEquals(0, clientInstanceManager.getLiveCount(Encoder.class));
        clientInstanceManager.assertNoUnknownDestroyed();
    }


    @Test
    public void testClientOnOpenFailureReleasesInstances() throws Exception {
        startServer(TesterEchoServer.Config.class);

        TesterInstanceManager clientInstanceManager = new TesterInstanceManager();
        WsWebSocketContainer wsContainer = (WsWebSocketContainer) ContainerProvider.getWebSocketContainer();
        clientInstanceManager.install(wsContainer);

        ClientEndpointConfig cec = ClientEndpointConfig.Builder.create().encoders(List.of(TesterEncoder.class)).build();
        try {
            wsContainer.connectToServer(TesterOnOpenFailClientEndpoint.class, cec,
                    new URI("ws://localhost:" + getPort() + TesterEchoServer.Config.PATH_BASIC));
            Assert.fail("The connection should have failed");
        } catch (IllegalArgumentException expected) {
            // Expected
        }

        // The session was never returned to the application so the end point and the encoder must be released
        Assert.assertEquals(1, clientInstanceManager.getDestroyedCount(TesterOnOpenFailClientEndpoint.class));
        Assert.assertEquals(0, clientInstanceManager.getLiveCount(TesterOnOpenFailClientEndpoint.class));
        Assert.assertEquals(1, clientInstanceManager.getDestroyedCount(Encoder.class));
        Assert.assertEquals(0, clientInstanceManager.getLiveCount(Encoder.class));
        clientInstanceManager.assertNoUnknownDestroyed();
    }


    public abstract static class InstanceManagerConfig extends TesterEndpointConfig {

        @Override
        public void contextInitialized(ServletContextEvent sce) {
            super.contextInitialized(sce);
            WsServerContainer sc = (WsServerContainer) sce.getServletContext()
                    .getAttribute(Constants.SERVER_CONTAINER_SERVLET_CONTEXT_ATTRIBUTE);
            instanceManager.install(sc);
        }
    }


    public static class OnOpenFailConfig extends InstanceManagerConfig {

        @Override
        protected ServerEndpointConfig getServerEndpointConfig() {
            return ServerEndpointConfig.Builder.create(OnOpenFailEndpoint.class, PATH)
                    .encoders(List.of(TesterEncoder.class)).build();
        }
    }


    public static class OnOpenAndOnErrorFailConfig extends InstanceManagerConfig {

        @Override
        protected ServerEndpointConfig getServerEndpointConfig() {
            return ServerEndpointConfig.Builder.create(OnOpenAndOnErrorFailEndpoint.class, PATH)
                    .encoders(List.of(TesterEncoder.class)).build();
        }
    }


    public static class PojoConfig extends InstanceManagerConfig {

        @Override
        protected Class<?> getEndpointClass() {
            return PojoEndpoint.class;
        }
    }


    public static class OnOpenFailEndpoint extends Endpoint {

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            throw new IllegalStateException("onOpen failed");
        }
    }


    public static class OnOpenAndOnErrorFailEndpoint extends Endpoint {

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            throw new IllegalStateException("onOpen failed");
        }

        @Override
        public void onError(Session session, Throwable thr) {
            throw new IllegalStateException("onError failed");
        }
    }


    @ServerEndpoint(value = PATH, encoders = { TesterEncoder.class })
    public static class PojoEndpoint {

        @OnMessage
        public String onMessage(String message) {
            return message;
        }
    }


    public static class TesterClientEndpoint extends Endpoint {

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            // NO-OP
        }
    }


    public static class TesterOnOpenFailClientEndpoint extends Endpoint {

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            throw new IllegalStateException("onOpen failed");
        }
    }


    public static class TesterEncoder implements Encoder.Text<Integer> {

        @Override
        public String encode(Integer object) {
            return object.toString();
        }
    }
}
