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
package org.apache.tomcat.websocket;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import jakarta.websocket.ClientEndpoint;
import jakarta.websocket.ClientEndpointConfig;
import jakarta.websocket.CloseReason;
import jakarta.websocket.CloseReason.CloseCodes;
import jakarta.websocket.DeploymentException;
import jakarta.websocket.Encoder;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.Extension;
import jakarta.websocket.SendHandler;
import jakarta.websocket.SendResult;
import jakarta.websocket.Session;
import jakarta.websocket.server.ServerEndpointConfig;

import org.junit.Assert;
import org.junit.Test;

public class TestWsSession {

    @Test
    public void testAppendCloseReasonWithTruncation01() {
        doTestAppendCloseReasonWithTruncation(100);
    }


    @Test
    public void testAppendCloseReasonWithTruncation02() {
        doTestAppendCloseReasonWithTruncation(119);
    }


    @Test
    public void testAppendCloseReasonWithTruncation03() {
        doTestAppendCloseReasonWithTruncation(120);
    }


    @Test
    public void testAppendCloseReasonWithTruncation04() {
        doTestAppendCloseReasonWithTruncation(121);
    }


    @Test
    public void testAppendCloseReasonWithTruncation05() {
        doTestAppendCloseReasonWithTruncation(122);
    }


    @Test
    public void testAppendCloseReasonWithTruncation06() {
        doTestAppendCloseReasonWithTruncation(123);
    }


    @Test
    public void testAppendCloseReasonWithTruncation07() {
        doTestAppendCloseReasonWithTruncation(124);
    }


    @Test
    public void testAppendCloseReasonWithTruncation08() {
        doTestAppendCloseReasonWithTruncation(125);
    }


    @Test
    public void testAppendCloseReasonWithTruncation09() {
        doTestAppendCloseReasonWithTruncation(150);
    }


    private void doTestAppendCloseReasonWithTruncation(int reasonLength) {
        StringBuilder reason = new StringBuilder(reasonLength);
        for (int i = 0; i < reasonLength; i++) {
            reason.append('a');
        }

        ByteBuffer buf = ByteBuffer.allocate(256);

        WsSession.appendCloseReasonWithTruncation(buf, reason.toString());

        // Check the position and contents
        if (reasonLength <= 123) {
            Assert.assertEquals(reasonLength, buf.position());
            for (int i = 0; i < reasonLength; i++) {
                Assert.assertEquals('a', buf.get(i));
            }
        } else {
            // Must have been truncated
            Assert.assertEquals(123, buf.position());
            for (int i = 0; i < 120; i++) {
                Assert.assertEquals('a', buf.get(i));
            }
            Assert.assertEquals(0xE2, buf.get(120) & 0xFF);
            Assert.assertEquals(0x80, buf.get(121) & 0xFF);
            Assert.assertEquals(0xA6, buf.get(122) & 0xFF);
        }
    }


    /*
     * Encoders that have been created must be released if a later encoder fails to initialise, since the session is
     * never created and nothing else will release them.
     */
    @Test
    public void testEncodersDestroyedWhenEncoderInitFails() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        ServerEndpointConfig sec =
                createServerEndpointConfig(TesterEndpoint.class, TesterEncoder.class, TesterInitFailEncoder.class);

        try {
            createServerSession(instanceManager, new TesterWsRemoteEndpoint(), sec);
            Assert.fail("Session creation should have failed");
        } catch (IllegalStateException expected) {
            // Expected
        }

        Assert.assertEquals(2, instanceManager.getDestroyedCount(Encoder.class));
        Assert.assertEquals(0, instanceManager.getLiveCount(Encoder.class));
        instanceManager.assertNoUnknownDestroyed();
    }


    @Test
    public void testEncodersDestroyedWhenEncoderCreationFails() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        ServerEndpointConfig sec = createServerEndpointConfig(TesterEndpoint.class, TesterEncoder.class,
                TesterNoDefaultConstructorEncoder.class);

        try {
            createServerSession(instanceManager, new TesterWsRemoteEndpoint(), sec);
            Assert.fail("Session creation should have failed");
        } catch (DeploymentException expected) {
            // Expected
        }

        Assert.assertEquals(1, instanceManager.getDestroyedCount(Encoder.class));
        Assert.assertEquals(0, instanceManager.getLiveCount(Encoder.class));
        instanceManager.assertNoUnknownDestroyed();
    }


    @Test
    public void testEncodersDestroyedWhenServerEndpointCreationFails() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        instanceManager.failOn(TesterEndpoint.class);
        ServerEndpointConfig sec = createServerEndpointConfig(TesterEndpoint.class, TesterEncoder.class);

        try {
            createServerSession(instanceManager, new TesterWsRemoteEndpoint(), sec);
            Assert.fail("Session creation should have failed");
        } catch (IllegalStateException expected) {
            // Expected
        }

        Assert.assertEquals(1, instanceManager.getDestroyedCount(Encoder.class));
        Assert.assertEquals(0, instanceManager.getLiveCount(Encoder.class));
        instanceManager.assertNoUnknownDestroyed();
    }


    @Test
    public void testEncodersDestroyedWhenServerEndpointConstructorFails() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        ServerEndpointConfig sec =
                createServerEndpointConfig(TesterConstructorFailEndpoint.class, TesterEncoder.class);

        try {
            createServerSession(instanceManager, new TesterWsRemoteEndpoint(), sec);
            Assert.fail("Session creation should have failed");
        } catch (DeploymentException expected) {
            // Expected
        }

        Assert.assertEquals(1, instanceManager.getDestroyedCount(Encoder.class));
        Assert.assertEquals(0, instanceManager.getLiveCount(Encoder.class));
        instanceManager.assertNoUnknownDestroyed();
    }


    @Test
    public void testEncodersDestroyedWhenServerEndpointRegistrationFails() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        instanceManager.failRegistrationOf(TesterEndpoint.class);
        // A non-default configurator means the endpoint instance is registered with, rather than created by, the
        // instance manager
        ServerEndpointConfig sec = ServerEndpointConfig.Builder.create(TesterEndpoint.class, "/test")
                .encoders(List.of(TesterEncoder.class)).configurator(new ServerEndpointConfig.Configurator() {
                }).build();

        try {
            createServerSession(instanceManager, new TesterWsRemoteEndpoint(), sec);
            Assert.fail("Session creation should have failed");
        } catch (DeploymentException expected) {
            // Expected
        }

        Assert.assertEquals(1, instanceManager.getDestroyedCount(Encoder.class));
        Assert.assertEquals(0, instanceManager.getLiveCount(Encoder.class));
        instanceManager.assertNoUnknownDestroyed();
    }


    @Test
    public void testEncodersDestroyedWhenClientEndpointCreationFails() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        instanceManager.failOn(TesterEndpoint.class);

        try {
            createClientSession(instanceManager, new TesterWsRemoteEndpoint(),
                    new EndpointClassHolder(TesterEndpoint.class), createClientEndpointConfig());
            Assert.fail("Session creation should have failed");
        } catch (IllegalStateException expected) {
            // Expected
        }

        Assert.assertEquals(1, instanceManager.getDestroyedCount(Encoder.class));
        Assert.assertEquals(0, instanceManager.getLiveCount(Encoder.class));
        instanceManager.assertNoUnknownDestroyed();
    }


    @Test
    public void testEncodersDestroyedWhenClientEndpointConstructorFails() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();

        try {
            createClientSession(instanceManager, new TesterWsRemoteEndpoint(),
                    new EndpointClassHolder(TesterConstructorFailEndpoint.class), createClientEndpointConfig());
            Assert.fail("Session creation should have failed");
        } catch (DeploymentException expected) {
            // Expected
        }

        Assert.assertEquals(1, instanceManager.getDestroyedCount(Encoder.class));
        Assert.assertEquals(0, instanceManager.getLiveCount(Encoder.class));
        instanceManager.assertNoUnknownDestroyed();
    }


    /*
     * Repeated closes of the remote endpoint must not pass the encoders to the instance manager more than once.
     */
    @Test
    public void testEncodersOnlyDestroyedOnce() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        TesterWsRemoteEndpoint remoteEndpoint = new TesterWsRemoteEndpoint();
        createServerSession(instanceManager, remoteEndpoint,
                createServerEndpointConfig(TesterEndpoint.class, TesterEncoder.class));
        remoteEndpoint.setTransformation(new TesterTransformation());

        remoteEndpoint.close();
        remoteEndpoint.close();

        Assert.assertEquals(2, remoteEndpoint.getCloseCount());
        Assert.assertEquals(1, instanceManager.getDestroyedCount(Encoder.class));
        Assert.assertEquals(0, instanceManager.getLiveCount(Encoder.class));
        instanceManager.assertNoUnknownDestroyed();
    }


    /*
     * A session for a connection that was never fully established (no transformation has been set so the close
     * message can not be sent) must still release the endpoint instance and the encoders when it is closed.
     */
    @Test
    public void testCloseImmediatelyConnectionNotEstablished() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        TesterWsRemoteEndpoint remoteEndpoint = new TesterWsRemoteEndpoint();
        WsSession wsSession = createServerSession(instanceManager, remoteEndpoint,
                createServerEndpointConfig(TesterEndpoint.class, TesterEncoder.class));
        Assert.assertEquals(1, instanceManager.getLiveCount(TesterEndpoint.class));
        Assert.assertEquals(1, instanceManager.getLiveCount(Encoder.class));

        wsSession.closeImmediately(new CloseReason(CloseCodes.CLOSED_ABNORMALLY, "Test"));

        Assert.assertFalse(wsSession.isOpen());
        Assert.assertTrue(wsSession.isClosed());
        Assert.assertEquals(1, remoteEndpoint.getCloseCount());
        Assert.assertEquals(0, instanceManager.getLiveCount(TesterEndpoint.class));
        Assert.assertEquals(0, instanceManager.getLiveCount(Encoder.class));
        instanceManager.assertNoUnknownDestroyed();
    }


    /*
     * If the close process has already been started (e.g. the endpoint closed the session in onOpen before failing)
     * the session is waiting for the closing handshake. Such a session is not registered with the container, so the
     * close has to be completed rather than waiting for a close timeout that is never processed.
     */
    @Test
    public void testCloseImmediatelyCompletesStartedClose() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        TesterWsRemoteEndpoint remoteEndpoint = new TesterWsRemoteEndpoint();
        WsSession wsSession = createServerSession(instanceManager, remoteEndpoint,
                createServerEndpointConfig(TesterEndpoint.class, TesterEncoder.class));
        remoteEndpoint.setTransformation(new TesterTransformation());

        wsSession.close();
        Assert.assertFalse(wsSession.isOpen());
        Assert.assertFalse(wsSession.isClosed());
        Assert.assertEquals(0, remoteEndpoint.getCloseCount());

        wsSession.closeImmediately(new CloseReason(CloseCodes.CLOSED_ABNORMALLY, "Test"));

        Assert.assertTrue(wsSession.isClosed());
        Assert.assertEquals(1, remoteEndpoint.getCloseCount());
        Assert.assertEquals(0, instanceManager.getLiveCount(TesterEndpoint.class));
        Assert.assertEquals(0, instanceManager.getLiveCount(Encoder.class));
        instanceManager.assertNoUnknownDestroyed();

        // A further call is a NO-OP
        wsSession.closeImmediately(new CloseReason(CloseCodes.CLOSED_ABNORMALLY, "Test"));
        Assert.assertEquals(1, remoteEndpoint.getCloseCount());
        instanceManager.assertNoUnknownDestroyed();
    }


    /*
     * The instance manager registered the POJO, not the PojoEndpointBase wrapper created for it, so it is the POJO
     * that must be destroyed when the session closes.
     */
    @Test
    public void testPojoEndpointInstanceDestroyedOnClose() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        TesterWsRemoteEndpoint remoteEndpoint = new TesterWsRemoteEndpoint();
        ClientEndpointConfig cec = createClientEndpointConfig();
        WsSession wsSession = createClientSession(instanceManager, remoteEndpoint,
                new PojoHolder(new TesterPojoEndpoint(), cec), cec);
        remoteEndpoint.setTransformation(new TesterTransformation());
        Assert.assertEquals(1, instanceManager.getLiveCount(TesterPojoEndpoint.class));

        wsSession.close();
        // Close message received from the remote endpoint
        wsSession.onClose(new CloseReason(CloseCodes.NORMAL_CLOSURE, ""));

        Assert.assertTrue(wsSession.isClosed());
        Assert.assertEquals(1, instanceManager.getDestroyedCount(TesterPojoEndpoint.class));
        Assert.assertEquals(0, instanceManager.getLiveCount(TesterPojoEndpoint.class));
        Assert.assertEquals(0, instanceManager.getLiveCount(Encoder.class));
        instanceManager.assertNoUnknownDestroyed();
    }


    @SafeVarargs
    private static ServerEndpointConfig createServerEndpointConfig(Class<?> endpointClass,
            Class<? extends Encoder>... encoders) {
        return ServerEndpointConfig.Builder.create(endpointClass, "/test").encoders(List.of(encoders)).build();
    }


    private static ClientEndpointConfig createClientEndpointConfig() {
        return ClientEndpointConfig.Builder.create().encoders(List.of(TesterEncoder.class)).build();
    }


    private static WsWebSocketContainer createContainer(TesterInstanceManager instanceManager) {
        WsWebSocketContainer container = new WsWebSocketContainer();
        instanceManager.install(container);
        return container;
    }


    private static WsSession createServerSession(TesterInstanceManager instanceManager,
            WsRemoteEndpointImplBase remoteEndpoint, ServerEndpointConfig sec) throws DeploymentException {
        return new WsSession(remoteEndpoint, createContainer(instanceManager), null, null, null, null, null,
                Collections.emptyList(), null, Collections.emptyMap(), false, sec);
    }


    private static WsSession createClientSession(TesterInstanceManager instanceManager,
            WsRemoteEndpointImplBase remoteEndpoint, ClientEndpointHolder holder, ClientEndpointConfig cec)
            throws DeploymentException {
        return new WsSession(holder, remoteEndpoint, createContainer(instanceManager), Collections.emptyList(), null,
                Collections.emptyMap(), false, cec);
    }


    public static class TesterEndpoint extends Endpoint {

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            // NO-OP
        }
    }


    public static class TesterConstructorFailEndpoint extends Endpoint {

        public TesterConstructorFailEndpoint() {
            throw new IllegalStateException("Endpoint creation failed");
        }

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            // NO-OP
        }
    }


    @ClientEndpoint
    public static class TesterPojoEndpoint {
    }


    public static class TesterEncoder implements Encoder.Text<String> {

        @Override
        public String encode(String object) {
            return object;
        }
    }


    public static class TesterInitFailEncoder implements Encoder.Text<Integer> {

        @Override
        public void init(EndpointConfig endpointConfig) {
            throw new IllegalStateException("Encoder initialisation failed");
        }

        @Override
        public String encode(Integer object) {
            return object.toString();
        }
    }


    public static class TesterNoDefaultConstructorEncoder implements Encoder.Text<Long> {

        public TesterNoDefaultConstructorEncoder(@SuppressWarnings("unused") String unused) {
            // NO-OP
        }

        @Override
        public String encode(Long object) {
            return object.toString();
        }
    }


    private static class TesterWsRemoteEndpoint extends WsRemoteEndpointImplBase {

        private final ReentrantLock lock = new ReentrantLock();
        private final AtomicInteger closeCount = new AtomicInteger();

        @Override
        protected void doWrite(SendHandler handler, long blockingWriteTimeoutExpiry, ByteBuffer... data) {
            for (ByteBuffer byteBuffer : data) {
                byteBuffer.position(byteBuffer.limit());
            }
            handler.onResult(new SendResult(getSession()));
        }

        @Override
        protected boolean isMasked() {
            return false;
        }

        @Override
        protected void doClose() {
            closeCount.incrementAndGet();
        }

        @Override
        protected ReentrantLock getLock() {
            return lock;
        }

        int getCloseCount() {
            return closeCount.get();
        }
    }


    private static class TesterTransformation implements Transformation {

        @Override
        public void setNext(Transformation t) {
            // NO-OP
        }

        @Override
        public boolean validateRsvBits(int i) {
            return i == 0;
        }

        @Override
        public Extension getExtensionResponse() {
            return null;
        }

        @Override
        public TransformationResult getMoreData(byte opCode, boolean fin, int rsv, ByteBuffer dest) {
            return TransformationResult.END_OF_FRAME;
        }

        @Override
        public boolean validateRsv(int rsv, byte opCode) {
            return rsv == 0;
        }

        @Override
        public List<MessagePart> sendMessagePart(List<MessagePart> messageParts) {
            return messageParts;
        }

        @Override
        public void close() {
            // NO-OP
        }
    }
}
