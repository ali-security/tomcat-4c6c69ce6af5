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
package org.apache.tomcat.websocket;

import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

import jakarta.websocket.ClientEndpointConfig;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.Extension;
import jakarta.websocket.SendHandler;
import jakarta.websocket.SendResult;
import jakarta.websocket.Session;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

/*
 * Checks that the write timeout applies to the complete message rather than being reset for each part of the message
 * that is written to the network.
 */
public class TestWsRemoteEndpointWriteTimeout {

    private static final long SEND_TIMEOUT = 60000;
    // Larger than the encoder / output buffers so the message is written in multiple parts
    private static final int MESSAGE_SIZE = Constants.DEFAULT_BUFFER_SIZE * 3 + 10;

    private TesterRemoteEndpoint remoteEndpoint;


    @Before
    public void setup() throws Exception {
        remoteEndpoint = new TesterRemoteEndpoint();
        WsSession wsSession = new WsSession(new EndpointHolder(new TesterEndpoint()), remoteEndpoint,
                new WsWebSocketContainer(), Collections.emptyList(), null, null, false,
                ClientEndpointConfig.Builder.create().build());
        wsSession.getUserProperties().put(Constants.BLOCKING_SEND_TIMEOUT_PROPERTY, Long.valueOf(SEND_TIMEOUT));
        remoteEndpoint.setTransformation(new TesterTransformation());
        remoteEndpoint.setSendTimeout(SEND_TIMEOUT);
    }


    @Test
    public void testAsyncTextMessageSingleTimeout() throws Exception {
        AtomicReference<SendResult> result = new AtomicReference<>();
        long start = System.currentTimeMillis();
        remoteEndpoint.sendStringByCompletion(createText(), result::set);

        Assert.assertNotNull(result.get());
        Assert.assertTrue(result.get().isOK());
        assertSingleTimeout(false, start);
    }


    @Test
    public void testBlockingTextMessageSingleTimeout() throws Exception {
        long start = System.currentTimeMillis();
        remoteEndpoint.sendString(createText());

        assertSingleTimeout(true, start);
    }


    @Test
    public void testBlockingWriterSingleTimeout() throws Exception {
        long start = System.currentTimeMillis();
        try (Writer w = remoteEndpoint.getSendWriter()) {
            w.write(createText());
        }

        assertSingleTimeout(true, start);
    }


    @Test
    public void testBlockingOutputStreamSingleTimeout() throws Exception {
        long start = System.currentTimeMillis();
        try (OutputStream os = remoteEndpoint.getSendStream()) {
            os.write(new byte[MESSAGE_SIZE]);
        }

        assertSingleTimeout(true, start);
    }


    private void assertSingleTimeout(boolean blocking, long start) {
        List<Long> expiries = remoteEndpoint.getWriteTimeoutExpiries();
        List<Boolean> blockingFlags = remoteEndpoint.getBlockingFlags();

        // Message must have been written in multiple parts for this test to be meaningful
        Assert.assertTrue(expiries.size() > 1);

        long expected = expiries.get(0).longValue();
        Assert.assertTrue(expected >= start + SEND_TIMEOUT);
        for (int i = 0; i < expiries.size(); i++) {
            Assert.assertEquals("Timeout reset for message part [" + i + "]", expected, expiries.get(i).longValue());
            Assert.assertEquals(Boolean.valueOf(blocking), blockingFlags.get(i));
        }
    }


    private static String createText() {
        StringBuilder sb = new StringBuilder(MESSAGE_SIZE);
        for (int i = 0; i < MESSAGE_SIZE; i++) {
            sb.append((char) ('a' + i % 26));
        }
        return sb.toString();
    }


    private static class TesterRemoteEndpoint extends WsRemoteEndpointImplBase {

        // Simulates a slow client so per part timeouts would be detectable
        private static final long WRITE_DELAY = 20;

        private final ReentrantLock lock = new ReentrantLock();
        private final List<Long> writeTimeoutExpiries = Collections.synchronizedList(new ArrayList<>());
        private final List<Boolean> blockingFlags = Collections.synchronizedList(new ArrayList<>());

        @Override
        protected void doWrite(SendHandler handler, long blockingWriteTimeoutExpiry, ByteBuffer... data) {
            Assert.fail();
        }

        @Override
        protected void doWrite(SendHandler handler, boolean blocking, long writeTimeoutExpiry, ByteBuffer... data) {
            writeTimeoutExpiries.add(Long.valueOf(writeTimeoutExpiry));
            blockingFlags.add(Boolean.valueOf(blocking));
            try {
                Thread.sleep(WRITE_DELAY);
            } catch (InterruptedException e) {
                handler.onResult(new SendResult(getSession(), e));
                return;
            }
            for (ByteBuffer buffer : data) {
                buffer.position(buffer.limit());
            }
            handler.onResult(new SendResult(getSession()));
        }

        @Override
        protected boolean isMasked() {
            return false;
        }

        @Override
        protected void doClose() {
            // NO-OP
        }

        @Override
        protected ReentrantLock getLock() {
            return lock;
        }

        List<Long> getWriteTimeoutExpiries() {
            return writeTimeoutExpiries;
        }

        List<Boolean> getBlockingFlags() {
            return blockingFlags;
        }
    }


    public static class TesterEndpoint extends Endpoint {

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            // NO-OP
        }
    }


    private static class TesterTransformation implements Transformation {

        @Override
        public boolean validateRsvBits(int i) {
            return false;
        }

        @Override
        public boolean validateRsv(int rsv, byte opCode) {
            return false;
        }

        @Override
        public void setNext(Transformation t) {
        }

        @Override
        public List<MessagePart> sendMessagePart(List<MessagePart> messageParts) {
            return messageParts;
        }

        @Override
        public TransformationResult getMoreData(byte opCode, boolean fin, int rsv, ByteBuffer dest)
                throws IOException {
            return TransformationResult.UNDERFLOW;
        }

        @Override
        public Extension getExtensionResponse() {
            return null;
        }

        @Override
        public void close() {
        }
    }
}
