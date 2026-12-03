package org.tamacat.httpd.core;

import static org.junit.jupiter.api.Assertions.*;

import org.tamacat.httpcore4.HttpEntityEnclosingRequest;
import org.tamacat.httpcore4.HttpRequest;
import org.tamacat.httpcore4.MethodNotSupportedException;
import org.tamacat.httpcore4.ProtocolVersion;
import org.tamacat.httpcore4.message.BasicRequestLine;
import org.junit.jupiter.api.Test;

public class StandardHttpRequestFactoryTest {

	@Test
	public void testIsOneOf() {
		String[] methods = new String[] {
				"HEAD", "GET", "POST"
		};
		assertTrue(StandardHttpRequestFactory.isOneOf(methods, "GET"));
		assertTrue(StandardHttpRequestFactory.isOneOf(methods, "POST"));
		assertTrue(StandardHttpRequestFactory.isOneOf(methods, "HEAD"));
		
		assertFalse(StandardHttpRequestFactory.isOneOf(methods, "PUT"));
		assertFalse(StandardHttpRequestFactory.isOneOf(methods, "DELETE"));
	}

	@Test
	public void testNewHttpRequestRequestLine() {
		StandardHttpRequestFactory factory = new StandardHttpRequestFactory();
		try {
			HttpRequest request = factory.newHttpRequest(
					new BasicRequestLine("GET", "/", new ProtocolVersion("HTTP",1,1)));
			assertEquals(false, request instanceof HttpEntityEnclosingRequest);
		} catch (MethodNotSupportedException e) {
			fail();
		};
		
		try {
			HttpRequest request = factory.newHttpRequest(
					new BasicRequestLine("HEAD", "/", new ProtocolVersion("HTTP",1,1)));
			assertEquals(false, request instanceof HttpEntityEnclosingRequest);
		} catch (MethodNotSupportedException e) {
			fail();
		};
		
		try {
			HttpRequest request = factory.newHttpRequest(
					new BasicRequestLine("POST", "/", new ProtocolVersion("HTTP",1,1)));
			assertEquals(true, request instanceof HttpEntityEnclosingRequest);
		} catch (MethodNotSupportedException e) {
			fail();
		};
		
		try {
			factory.newHttpRequest(new BasicRequestLine("MKCOL", "/", new ProtocolVersion("HTTP",1,1)));
			fail();
		} catch (MethodNotSupportedException e) {
			assertTrue(true);
		};
		
		try {
			factory.newHttpRequest(new BasicRequestLine("ERROR", "/", new ProtocolVersion("HTTP",1,1)));
			fail();
		} catch (MethodNotSupportedException e) {
			assertTrue(true);
		};
		try {
			factory.newHttpRequest(null);
			fail();
		} catch (IllegalArgumentException e) {
			assertTrue(true);
		} catch (MethodNotSupportedException e) {
			fail();
		};	}

	@Test
	public void testNewHttpRequestStringString() {
		StandardHttpRequestFactory factory = new StandardHttpRequestFactory();
		try {
			HttpRequest request = factory.newHttpRequest("GET", "/");
			assertEquals(false, request instanceof HttpEntityEnclosingRequest);
		} catch (MethodNotSupportedException e) {
			fail();
		};
		
		try {
			HttpRequest request = factory.newHttpRequest("HEAD", "/");
			assertEquals(false, request instanceof HttpEntityEnclosingRequest);
		} catch (MethodNotSupportedException e) {
			fail();
		};
		
		try {
			HttpRequest request = factory.newHttpRequest("POST", "/");
			assertEquals(true, request instanceof HttpEntityEnclosingRequest);
		} catch (MethodNotSupportedException e) {
			fail();
		};
		
		try {
			factory.newHttpRequest("MKCOL", "/");
			fail();
		} catch (MethodNotSupportedException e) {
			assertTrue(true);
		};
		
		try {
			factory.newHttpRequest("ERROR", "/");
			fail();
		} catch (MethodNotSupportedException e) {
			assertTrue(true);
		};
		
		try {
			factory.newHttpRequest(null, null);
			fail();
		} catch (MethodNotSupportedException e) {
			assertTrue(true);
		};	}


	/**
	 * The request URI is normalized when the request is created, so everything
	 * after it - the choice of the service included - sees the normalized path.
	 * A path that cannot be normalized is kept as sent (DefaultHttpService answers
	 * it with 400), and so is a path with nothing to normalize.
	 */
	@Test
	public void testNewHttpRequestNormalizesThePath() throws Exception {
		StandardHttpRequestFactory factory = new StandardHttpRequestFactory();
		ProtocolVersion http11 = new ProtocolVersion("HTTP", 1, 1);
		String[][] cases = {
			//sent                               created
			{"/app/../admin/x?q=/../",           "/admin/x?q=/../"},
			{"/app/%2e%2e/admin/x",              "/admin/x"},
			{"//admin/x",                        "/admin/x"},
			{"http://localhost/app/../admin/x",  "/admin/x"},
			{"/../x",                            "/../x"},
			{"/app/..;x/admin/x",                "/app/..;x/admin/x"},
			{"/app/a..b/x.html",                 "/app/a..b/x.html"},
		};
		for (String[] c : cases) {
			HttpRequest get = factory.newHttpRequest(new BasicRequestLine("GET", c[0], http11));
			assertEquals(c[1], get.getRequestLine().getUri(), c[0]);
			assertEquals("GET", get.getRequestLine().getMethod());
			assertEquals(http11, get.getRequestLine().getProtocolVersion());

			HttpRequest post = factory.newHttpRequest(new BasicRequestLine("POST", c[0], http11));
			assertEquals(c[1], post.getRequestLine().getUri(), c[0]);
			assertTrue(post instanceof HttpEntityEnclosingRequest);

			assertEquals(c[1], factory.newHttpRequest("GET", c[0]).getRequestLine().getUri(), c[0]);
		}
		BasicRequestLine normalized = new BasicRequestLine("GET", "/app/x", http11);
		assertSame(normalized, StandardHttpRequestFactory.normalize(normalized));
	}
}
