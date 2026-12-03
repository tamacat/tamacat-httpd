/*
 * ====================================================================
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 * ====================================================================
 *
 * This software consists of voluntary contributions made by many
 * individuals on behalf of the Apache Software Foundation.  For more
 * information on the Apache Software Foundation, please see
 * <http://www.apache.org/>.
 *
 */

package org.tamacat.httpcore4.impl.io;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;

import org.tamacat.httpcore4.ConnectionClosedException;
import org.tamacat.httpcore4.Consts;
import org.tamacat.httpcore4.Header;
import org.tamacat.httpcore4.MalformedChunkCodingException;
import org.tamacat.httpcore4.MessageConstraintException;
import org.tamacat.httpcore4.TruncatedChunkException;
import org.tamacat.httpcore4.config.MessageConstraints;
import org.tamacat.httpcore4.impl.SessionInputBufferMock;
import org.tamacat.httpcore4.impl.SessionOutputBufferMock;
import org.tamacat.httpcore4.io.SessionInputBuffer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class TestChunkCoding {

    @Test
    public void testConstructors() throws Exception {
        try {
            new ChunkedInputStream((SessionInputBuffer)null);
            Assertions.fail("IllegalArgumentException should have been thrown");
        } catch (final IllegalArgumentException ex) {
            // expected
        }
        new MalformedChunkCodingException();
        new MalformedChunkCodingException("");
    }

    private final static String CHUNKED_INPUT
        = "10;key=\"value\"\r\n1234567890123456\r\n5\r\n12345\r\n0\r\nFooter1: abcde\r\nFooter2: fghij\r\n";

    private final static String CHUNKED_RESULT
        = "123456789012345612345";

    // Test for when buffer is larger than chunk size
    @Test
    public void testChunkedInputStreamLargeBuffer() throws IOException {
        final ChunkedInputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(CHUNKED_INPUT, Consts.ISO_8859_1));
        final byte[] buffer = new byte[300];
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        int len;
        while ((len = in.read(buffer)) > 0) {
            out.write(buffer, 0, len);
        }
        Assertions.assertEquals(-1, in.read(buffer));
        Assertions.assertEquals(-1, in.read(buffer));

        in.close();

        final String result = new String(out.toByteArray(), Consts.ISO_8859_1);
        Assertions.assertEquals(result, CHUNKED_RESULT);

        final Header[] footers = in.getFooters();
        Assertions.assertNotNull(footers);
        Assertions.assertEquals(2, footers.length);
        Assertions.assertEquals("Footer1", footers[0].getName());
        Assertions.assertEquals("abcde", footers[0].getValue());
        Assertions.assertEquals("Footer2", footers[1].getName());
        Assertions.assertEquals("fghij", footers[1].getValue());
    }

    //Test for when buffer is smaller than chunk size.
    @Test
    public void testChunkedInputStreamSmallBuffer() throws IOException {
        final ChunkedInputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(CHUNKED_INPUT, Consts.ISO_8859_1));

        final byte[] buffer = new byte[7];
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        int len;
        while ((len = in.read(buffer)) > 0) {
            out.write(buffer, 0, len);
        }
        Assertions.assertEquals(-1, in.read(buffer));
        Assertions.assertEquals(-1, in.read(buffer));

        in.close();

        final Header[] footers = in.getFooters();
        Assertions.assertNotNull(footers);
        Assertions.assertEquals(2, footers.length);
        Assertions.assertEquals("Footer1", footers[0].getName());
        Assertions.assertEquals("abcde", footers[0].getValue());
        Assertions.assertEquals("Footer2", footers[1].getName());
        Assertions.assertEquals("fghij", footers[1].getValue());
    }

    // One byte read
    @Test
    public void testChunkedInputStreamOneByteRead() throws IOException {
        final String s = "5\r\n01234\r\n5\r\n56789\r\n0\r\n";
        final ChunkedInputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        int ch;
        int i = '0';
        while ((ch = in.read()) != -1) {
            Assertions.assertEquals(i, ch);
            i++;
        }
        Assertions.assertEquals(-1, in.read());
        Assertions.assertEquals(-1, in.read());

        in.close();
    }

    @Test
    public void testAvailable() throws IOException {
        final String s = "5\r\n12345\r\n0\r\n";
        final ChunkedInputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        Assertions.assertEquals(0, in.available());
        in.read();
        Assertions.assertEquals(4, in.available());
        in.close();
    }

    @Test
    public void testChunkedInputStreamClose() throws IOException {
        final String s = "5\r\n01234\r\n5\r\n56789\r\n0\r\n";
        final ChunkedInputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        in.close();
        in.close();
        try {
            in.read();
            Assertions.fail("IOException should have been thrown");
        } catch (final IOException ex) {
            // expected
        }
        final byte[] tmp = new byte[10];
        try {
            in.read(tmp);
            Assertions.fail("IOException should have been thrown");
        } catch (final IOException ex) {
            // expected
        }
        try {
            in.read(tmp, 0, tmp.length);
            Assertions.fail("IOException should have been thrown");
        } catch (final IOException ex) {
            // expected
        }
    }

    @Test
    public void testChunkedOutputStreamClose() throws IOException {
        final ChunkedOutputStream out = new ChunkedOutputStream(
                2048, new SessionOutputBufferMock());
        out.close();
        out.close();
        try {
            out.write(new byte[] {1,2,3});
            Assertions.fail("IOException should have been thrown");
        } catch (final IOException ex) {
            // expected
        }
        try {
            out.write(1);
            Assertions.fail("IOException should have been thrown");
        } catch (final IOException ex) {
            // expected
        }
    }

    // Missing closing chunk
    @Test
    public void testChunkedInputStreamNoClosingChunk() throws IOException {
        final String s = "5\r\n01234\r\n";
        final ChunkedInputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        final byte[] tmp = new byte[5];
        Assertions.assertEquals(5, in.read(tmp));
        Assertions.assertThrows(ConnectionClosedException.class, () -> in.read());
        Assertions.assertThrows(ConnectionClosedException.class, () -> in.close());
    }

    // Truncated stream (missing closing CRLF)
    @Test
    public void testCorruptChunkedInputStreamTruncatedCRLF() throws IOException {
        final String s = "5\r\n01234";
        final ChunkedInputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        final byte[] tmp = new byte[5];
        Assertions.assertEquals(5, in.read(tmp));
        Assertions.assertThrows(MalformedChunkCodingException.class, () -> in.read());
        in.close();
    }

    // Missing \r\n at the end of the first chunk
    @Test
    public void testCorruptChunkedInputStreamMissingCRLF() throws IOException {
        final String s = "5\r\n012345\r\n56789\r\n0\r\n";
        final InputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        final byte[] buffer = new byte[300];
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        Assertions.assertThrows(MalformedChunkCodingException.class, () -> {
            int len;
            while ((len = in.read(buffer)) > 0) {
                out.write(buffer, 0, len);
            }
        });
        in.close();
    }

    // Missing LF
    @Test
    public void testCorruptChunkedInputStreamMissingLF() throws IOException {
        final String s = "5\r01234\r\n5\r\n56789\r\n0\r\n";
        final InputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        Assertions.assertThrows(MalformedChunkCodingException.class, () -> in.read());
        in.close();
    }

    // Invalid chunk size
    @Test
    public void testCorruptChunkedInputStreamInvalidSize() throws IOException {
        final String s = "whatever\r\n01234\r\n5\r\n56789\r\n0\r\n";
        final InputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        Assertions.assertThrows(MalformedChunkCodingException.class, () -> in.read());
        in.close();
    }

    // Negative chunk size
    @Test
    public void testCorruptChunkedInputStreamNegativeSize() throws IOException {
        final String s = "-5\r\n01234\r\n5\r\n56789\r\n0\r\n";
        final InputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        Assertions.assertThrows(MalformedChunkCodingException.class, () -> in.read());
        in.close();
    }

    // Truncated chunk
    @Test
    public void testCorruptChunkedInputStreamTruncatedChunk() throws IOException {
        final String s = "3\r\n12";
        final InputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        final byte[] buffer = new byte[300];
        Assertions.assertEquals(2, in.read(buffer));
        Assertions.assertThrows(TruncatedChunkException.class, () -> in.read(buffer));
        in.close();
    }

    // Invalid footer
    @Test
    public void testCorruptChunkedInputStreamInvalidFooter() throws IOException {
        final String s = "1\r\n0\r\n0\r\nstuff\r\n";
        final InputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        in.read();
        Assertions.assertThrows(MalformedChunkCodingException.class, () -> in.read());
        in.close();
    }

    @Test
    public void testCorruptChunkedInputStreamClose() throws IOException {
        final String s = "whatever\r\n01234\r\n5\r\n56789\r\n0\r\n";
        final InputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        try {
            in.read();
            Assertions.fail("MalformedChunkCodingException expected");
        } catch (final MalformedChunkCodingException ex) {
        }
        in.close();
    }

    @Test
    public void testEmptyChunkedInputStream() throws IOException {
        final String input = "0\r\n";
        final InputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(input, Consts.ISO_8859_1));
        final byte[] buffer = new byte[300];
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        int len;
        while ((len = in.read(buffer)) > 0) {
            out.write(buffer, 0, len);
        }
        Assertions.assertEquals(0, out.size());
        in.close();
    }

    @Test
    public void testTooLongChunkHeader() throws IOException {
        final String input = "5; and some very looooong commend\r\n12345\r\n0\r\n";
        final InputStream in1 = new ChunkedInputStream(
                new SessionInputBufferMock(input, MessageConstraints.DEFAULT, Consts.ISO_8859_1));
        final byte[] buffer = new byte[300];
        Assertions.assertEquals(5, in1.read(buffer));
        in1.close();

        final InputStream in2 = new ChunkedInputStream(
                new SessionInputBufferMock(input, MessageConstraints.lineLen(10), Consts.ISO_8859_1));
        try {
            in2.read(buffer);
            Assertions.fail("MessageConstraintException expected");
        } catch (final MessageConstraintException ex) {
        } finally {
            try {
                in2.close();
            } catch (final MessageConstraintException ex) {
            }
        }
    }

    @Test
    public void testChunkedConsistence() throws IOException {
        final String input = "76126;27823abcd;:q38a-\nkjc\rk%1ad\tkh/asdui\r\njkh+?\\suweb";
        final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        final OutputStream out = new ChunkedOutputStream(2048, new SessionOutputBufferMock(buffer));
        out.write(input.getBytes(Consts.ISO_8859_1));
        out.flush();
        out.close();
        out.close();
        buffer.close();
        final InputStream in = new ChunkedInputStream(new SessionInputBufferMock(buffer.toByteArray()));

        final byte[] d = new byte[10];
        final ByteArrayOutputStream result = new ByteArrayOutputStream();
        int len = 0;
        while ((len = in.read(d)) > 0) {
            result.write(d, 0, len);
        }

        final String output = new String(result.toByteArray(), Consts.ISO_8859_1);
        Assertions.assertEquals(input, output);
        in.close();
}

    @Test
    public void testChunkedOutputStream() throws IOException {
        final SessionOutputBufferMock buffer = new SessionOutputBufferMock();
        final ChunkedOutputStream out = new ChunkedOutputStream(2, buffer);
        out.write('1');
        out.write('2');
        out.write('3');
        out.write('4');
        out.finish();
        out.close();

        final byte [] rawdata =  buffer.getData();

        Assertions.assertEquals(19, rawdata.length);
        Assertions.assertEquals('2', rawdata[0]);
        Assertions.assertEquals('\r', rawdata[1]);
        Assertions.assertEquals('\n', rawdata[2]);
        Assertions.assertEquals('1', rawdata[3]);
        Assertions.assertEquals('2', rawdata[4]);
        Assertions.assertEquals('\r', rawdata[5]);
        Assertions.assertEquals('\n', rawdata[6]);
        Assertions.assertEquals('2', rawdata[7]);
        Assertions.assertEquals('\r', rawdata[8]);
        Assertions.assertEquals('\n', rawdata[9]);
        Assertions.assertEquals('3', rawdata[10]);
        Assertions.assertEquals('4', rawdata[11]);
        Assertions.assertEquals('\r', rawdata[12]);
        Assertions.assertEquals('\n', rawdata[13]);
        Assertions.assertEquals('0', rawdata[14]);
        Assertions.assertEquals('\r', rawdata[15]);
        Assertions.assertEquals('\n', rawdata[16]);
        Assertions.assertEquals('\r', rawdata[17]);
        Assertions.assertEquals('\n', rawdata[18]);
    }

    @Test
    public void testChunkedOutputStreamLargeChunk() throws IOException {
        final SessionOutputBufferMock buffer = new SessionOutputBufferMock();
        final ChunkedOutputStream out = new ChunkedOutputStream(2, buffer);
        out.write(new byte[] {'1', '2', '3', '4'});
        out.finish();
        out.close();

        final byte [] rawdata =  buffer.getData();

        Assertions.assertEquals(14, rawdata.length);
        Assertions.assertEquals('4', rawdata[0]);
        Assertions.assertEquals('\r', rawdata[1]);
        Assertions.assertEquals('\n', rawdata[2]);
        Assertions.assertEquals('1', rawdata[3]);
        Assertions.assertEquals('2', rawdata[4]);
        Assertions.assertEquals('3', rawdata[5]);
        Assertions.assertEquals('4', rawdata[6]);
        Assertions.assertEquals('\r', rawdata[7]);
        Assertions.assertEquals('\n', rawdata[8]);
        Assertions.assertEquals('0', rawdata[9]);
        Assertions.assertEquals('\r', rawdata[10]);
        Assertions.assertEquals('\n', rawdata[11]);
        Assertions.assertEquals('\r', rawdata[12]);
        Assertions.assertEquals('\n', rawdata[13]);
    }

    @Test
    public void testChunkedOutputStreamSmallChunk() throws IOException {
        final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        final ChunkedOutputStream out = new ChunkedOutputStream(2, new SessionOutputBufferMock(buffer));
        out.write('1');
        out.finish();
        out.close();

        final byte [] rawdata =  buffer.toByteArray();

        Assertions.assertEquals(11, rawdata.length);
        Assertions.assertEquals('1', rawdata[0]);
        Assertions.assertEquals('\r', rawdata[1]);
        Assertions.assertEquals('\n', rawdata[2]);
        Assertions.assertEquals('1', rawdata[3]);
        Assertions.assertEquals('\r', rawdata[4]);
        Assertions.assertEquals('\n', rawdata[5]);
        Assertions.assertEquals('0', rawdata[6]);
        Assertions.assertEquals('\r', rawdata[7]);
        Assertions.assertEquals('\n', rawdata[8]);
        Assertions.assertEquals('\r', rawdata[9]);
        Assertions.assertEquals('\n', rawdata[10]);
    }

    @Test
    public void testResumeOnSocketTimeoutInData() throws IOException {
        final String s = "5\r\n01234\r\n5\r\n5\0006789\r\na\r\n0123\000456789\r\n0\r\n";
        final SessionInputBuffer sessbuf = new SessionInputBufferMock(
                new TimeoutByteArrayInputStream(s.getBytes(Consts.ISO_8859_1)), 16);
        final InputStream in = new ChunkedInputStream(sessbuf);

        final byte[] tmp = new byte[3];

        int bytesRead = 0;
        int timeouts = 0;

        int i = 0;
        while (i != -1) {
            try {
                i = in.read(tmp);
                if (i > 0) {
                    bytesRead += i;
                }
            } catch (final InterruptedIOException ex) {
                timeouts++;
            }
        }
        Assertions.assertEquals(20, bytesRead);
        Assertions.assertEquals(2, timeouts);
        in.close();
}

    @Test
    public void testResumeOnSocketTimeoutInChunk() throws IOException {
        final String s = "5\000\r\000\n\00001234\r\n\0005\r\n56789\r\na\r\n0123456789\r\n\0000\r\n";
        final SessionInputBuffer sessbuf = new SessionInputBufferMock(
                new TimeoutByteArrayInputStream(s.getBytes(Consts.ISO_8859_1)), 16);
        final InputStream in = new ChunkedInputStream(sessbuf);

        final byte[] tmp = new byte[3];

        int bytesRead = 0;
        int timeouts = 0;

        int i = 0;
        while (i != -1) {
            try {
                i = in.read(tmp);
                if (i > 0) {
                    bytesRead += i;
                }
            } catch (final InterruptedIOException ex) {
                timeouts++;
            }
        }
        Assertions.assertEquals(20, bytesRead);
        Assertions.assertEquals(5, timeouts);
        in.close();
}

    // A bare CR in the chunk size is not a line ending: "2\r5\n" must not be read as
    // a chunk size of 0x25 (a request smuggling vector). Apache Tomcat 11.0.29
    // accepted it when the application called available() and fixed it in 11.0.30.
    // The reverse proxy does not pass the client's chunk framing on: it decodes the
    // body with this class and sends the backend chunks of its own encoding.
    // Note: a bare CR inside a chunk extension ("2;a\r5\n") is not rejected here;
    // the extension is skipped and the chunk size is read as 2.
    @Test
    public void testChunkHeaderWithBareCrIsRejected() throws IOException {
        final String s = "3\r\nabc\r\n2\r5\n" + "x".repeat(37) + "\r\n0\r\n\r\n";
        final InputStream in = new ChunkedInputStream(
                new SessionInputBufferMock(s, Consts.ISO_8859_1));
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[64];
        Assertions.assertThrows(MalformedChunkCodingException.class, () -> {
            int len;
            while ((len = in.read(buffer)) != -1) {
                out.write(buffer, 0, len);
            }
        });
        Assertions.assertEquals("abc", new String(out.toByteArray(), Consts.ISO_8859_1));
        in.close();
    }

    // The same when reading stops right after the CR and resumes later, which is
    // the condition under which Tomcat 11.0.29 resumed in the wrong parser state.
    @Test
    public void testChunkHeaderWithBareCrIsRejectedWhenResumedAfterTheCr() throws IOException {
        final String s = "3\r\nabc\r\n2\r\0005\n" + "x".repeat(37) + "\r\n0\r\n\r\n";
        final SessionInputBuffer sessbuf = new SessionInputBufferMock(
                new TimeoutByteArrayInputStream(s.getBytes(Consts.ISO_8859_1)), 16);
        final InputStream in = new ChunkedInputStream(sessbuf);

        final byte[] tmp = new byte[64];
        int bytesRead = 0;
        int timeouts = 0;
        boolean rejected = false;
        while (!rejected) {
            try {
                final int i = in.read(tmp);
                if (i == -1) {
                    break;
                }
                bytesRead += i;
            } catch (final MalformedChunkCodingException ex) {
                rejected = true;
            } catch (final InterruptedIOException ex) {
                timeouts++;
            }
        }
        Assertions.assertTrue(rejected, "the chunk header \"2\\r5\" must be rejected");
        Assertions.assertEquals(3, bytesRead);
        Assertions.assertEquals(1, timeouts);
        in.close();
    }

    // Test for when buffer is larger than chunk size
    @Test
    public void testHugeChunk() throws IOException {
        final ChunkedInputStream in = new ChunkedInputStream(
                new SessionInputBufferMock("1234567890abcdef\r\n01234567", Consts.ISO_8859_1));
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < 8; ++i) {
            out.write(in.read());
        }

        final String result = new String(out.toByteArray(), Consts.ISO_8859_1);
        Assertions.assertEquals("01234567", result);
    }

}

