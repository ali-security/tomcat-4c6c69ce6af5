/*
 *  Licensed to the Apache Software Foundation (ASF) under one or more
 *  contributor license agreements.  See the NOTICE file distributed with
 *  this work for additional information regarding copyright ownership.
 *  The ASF licenses this file to You under the Apache License, Version 2.0
 *  (the "License"); you may not use this file except in compliance with
 *  the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package org.apache.tomcat.websocket.server;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import org.apache.tomcat.unittest.TesterServletContext;

public class TestWsWriteTimeout {

    private WsServerContainer serverContainer;
    private WsWriteTimeout wsWriteTimeout;


    @Before
    public void setup() {
        serverContainer = new WsServerContainer(new TesterServletContext());
        wsWriteTimeout = serverContainer.getTimeout();
    }


    /*
     * Two writes that have the same timeout expiry must both time out.
     */
    @Test
    public void testSameTimeoutExpiry() {
        long expiry = System.currentTimeMillis() - 1000;
        TesterEndpoint endpoint1 = new TesterEndpoint(serverContainer, expiry);
        TesterEndpoint endpoint2 = new TesterEndpoint(serverContainer, expiry);

        try {
            wsWriteTimeout.register(endpoint1);
            wsWriteTimeout.register(endpoint2);

            wsWriteTimeout.backgroundProcess();

            Assert.assertTrue(endpoint1.getTimeoutCount() > 0);
            Assert.assertTrue(endpoint2.getTimeoutCount() > 0);
        } finally {
            wsWriteTimeout.unregister(endpoint1);
            wsWriteTimeout.unregister(endpoint2);
        }
    }


    /*
     * The timeout expiry of a registered endpoint may change (e.g. a write completes and another starts). An expired
     * endpoint must still be timed out regardless of the order in which the endpoints were registered.
     */
    @Test
    public void testChangedTimeoutExpiry() {
        long now = System.currentTimeMillis();
        TesterEndpoint endpoint1 = new TesterEndpoint(serverContainer, now + 100000);
        TesterEndpoint endpoint2 = new TesterEndpoint(serverContainer, now + 200000);

        try {
            wsWriteTimeout.register(endpoint1);
            wsWriteTimeout.register(endpoint2);

            // A new write extends the timeout of endpoint1
            endpoint1.setTimeoutExpiry(now + 300000);
            // The write for endpoint2 has expired
            endpoint2.setTimeoutExpiry(now - 1000);

            wsWriteTimeout.backgroundProcess();

            Assert.assertEquals(0, endpoint1.getTimeoutCount());
            Assert.assertTrue(endpoint2.getTimeoutCount() > 0);
        } finally {
            wsWriteTimeout.unregister(endpoint1);
            wsWriteTimeout.unregister(endpoint2);
        }
    }


    /*
     * An endpoint that is no longer registered must not be timed out.
     */
    @Test
    public void testUnregister() {
        long now = System.currentTimeMillis();
        TesterEndpoint endpoint1 = new TesterEndpoint(serverContainer, now + 100000);
        TesterEndpoint endpoint2 = new TesterEndpoint(serverContainer, now + 100000);

        try {
            wsWriteTimeout.register(endpoint1);
            wsWriteTimeout.register(endpoint2);

            wsWriteTimeout.unregister(endpoint1);

            endpoint1.setTimeoutExpiry(now - 1000);
            endpoint2.setTimeoutExpiry(now - 1000);

            wsWriteTimeout.backgroundProcess();

            Assert.assertEquals(0, endpoint1.getTimeoutCount());
            Assert.assertTrue(endpoint2.getTimeoutCount() > 0);
        } finally {
            wsWriteTimeout.unregister(endpoint1);
            wsWriteTimeout.unregister(endpoint2);
        }
    }


    private static class TesterEndpoint extends WsRemoteEndpointImplServer {

        private final WsWriteTimeout wsWriteTimeout;
        private final AtomicInteger timeoutCount = new AtomicInteger();
        private volatile long timeoutExpiry;

        TesterEndpoint(WsServerContainer serverContainer, long timeoutExpiry) {
            super(null, null, serverContainer, null);
            this.wsWriteTimeout = serverContainer.getTimeout();
            this.timeoutExpiry = timeoutExpiry;
        }

        @Override
        protected long getTimeoutExpiry() {
            return timeoutExpiry;
        }

        void setTimeoutExpiry(long timeoutExpiry) {
            this.timeoutExpiry = timeoutExpiry;
        }

        @Override
        protected void onTimeout(boolean useDispatch) {
            timeoutCount.incrementAndGet();
            wsWriteTimeout.unregister(this);
        }

        @Override
        protected void onTimeout(boolean useDispatch, long now) {
            if (getTimeoutExpiry() < now) {
                onTimeout(useDispatch);
            }
        }

        int getTimeoutCount() {
            return timeoutCount.get();
        }
    }
}
