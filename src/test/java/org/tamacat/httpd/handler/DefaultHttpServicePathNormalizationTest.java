/*
 * Copyright (c) 2026 tamacat.org
 * All rights reserved.
 */
package org.tamacat.httpd.handler;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tamacat.httpcore4.HttpRequest;
import org.tamacat.httpcore4.HttpResponse;
import org.tamacat.httpcore4.entity.StringEntity;
import org.tamacat.httpcore4.impl.DefaultHttpResponseFactory;
import org.tamacat.httpcore4.protocol.BasicHttpContext;
import org.tamacat.httpcore4.protocol.HttpContext;
import org.tamacat.httpcore4.protocol.HttpCoreContext;
import org.tamacat.httpcore4.protocol.HttpRequestHandler;
import org.tamacat.httpcore4.protocol.ResponseContent;
import org.tamacat.httpcore4.protocol.UriHttpRequestHandlerMapper;
import org.tamacat.httpd.core.HttpProcessorBuilder;
import org.tamacat.httpd.core.KeepAliveConnReuseStrategy;
import org.tamacat.httpd.core.ServerHttpConnection;
import org.tamacat.httpd.core.StandardHttpRequestFactory;

/**
 * <p>The request path is normalized before the service is chosen: a raw request
 * goes through the connection, the request factory and the service, as it does
 * in the server, to two services "/app/" and "/admin/". "/app/../admin/x" is the
 * "/admin/" service and its handler gets "/admin/x"; before, "/app/" got it and
 * the backend resolved the "..". A path that cannot be normalized is answered
 * with 400 and reaches no handler.
 */
public class DefaultHttpServicePathNormalizationTest {

	DefaultHttpService service;
	Recording app;
	Recording admin;
	HttpContext context;

	static class Recording implements HttpRequestHandler {
		final String name;
		final List<String> uris = new ArrayList<>();

		Recording(String name) {
			this.name = name;
		}

		@Override
		public void handle(HttpRequest request, HttpResponse response, HttpContext context) {
			String uri = request.getRequestLine().getUri();
			uris.add(uri);
			response.setStatusCode(200);
			response.setEntity(new StringEntity(name + " " + uri, StandardCharsets.UTF_8));
		}
	}

	/** A socket that reads the given bytes and keeps what is written. */
	static class ScriptedSocket extends Socket {
		final InputStream in;
		final ByteArrayOutputStream out = new ByteArrayOutputStream();

		ScriptedSocket(byte[] request) {
			in = new ByteArrayInputStream(request);
		}

		@Override
		public InputStream getInputStream() {
			return in;
		}

		@Override
		public OutputStream getOutputStream() {
			return out;
		}

		@Override
		public synchronized void close() {
		}
	}

	@BeforeEach
	public void setUp() {
		service = new DefaultHttpService(
			new HttpProcessorBuilder().addInterceptor(new ResponseContent()),
			new KeepAliveConnReuseStrategy(),
			new DefaultHttpResponseFactory(), null, null);
		app = new Recording("app");
		admin = new Recording("admin");
		UriHttpRequestHandlerMapper mapper = new UriHttpRequestHandlerMapper();
		mapper.register("/app/*", app);
		mapper.register("/admin/*", admin);
		service.handleMapper = mapper;
	}

	/** Sends one request as raw bytes and returns the raw response. */
	String exchange(String uri) throws Exception {
		String request = "GET " + uri + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n";
		ScriptedSocket socket = new ScriptedSocket(request.getBytes(StandardCharsets.ISO_8859_1));
		ServerHttpConnection conn = new ServerHttpConnection(8192, new StandardHttpRequestFactory());
		conn.bind(socket);
		context = new BasicHttpContext();
		service.handleRequest(conn, context);
		return new String(socket.out.toByteArray(), StandardCharsets.UTF_8);
	}

	static String statusLine(String response) {
		return response.substring(0, response.indexOf("\r\n"));
	}

	static String body(String response) {
		return response.substring(response.indexOf("\r\n\r\n") + 4);
	}

	String requestUri() {
		return ((HttpRequest) context.getAttribute(HttpCoreContext.HTTP_REQUEST))
			.getRequestLine().getUri();
	}

	/**
	 * The service, the handler and the request in the context (for the response
	 * interceptors) all have the normalized path; the query is kept as sent.
	 */
	@Test
	public void testTheServiceIsChosenByTheNormalizedPath() throws Exception {
		String[][] cases = {
			//sent                           handler  handled URI
			{"/app/../admin/x",              "admin", "/admin/x"},
			{"/app/%2e%2e/admin/x",          "admin", "/admin/x"},
			{"/app/.%2E/admin/x?q=/../app/", "admin", "/admin/x?q=/../app/"},
			{"//admin/x",                    "admin", "/admin/x"},
			{"/./admin/x",                   "admin", "/admin/x"},
			{"/app/x/../y",                  "app",   "/app/y"},
			{"/app/x/..",                    "app",   "/app/"},
			{"http://localhost/app/../admin/x", "admin", "/admin/x"},
		};
		for (String[] c : cases) {
			String response = exchange(c[0]);
			assertEquals("HTTP/1.1 200 OK", statusLine(response), c[0]);
			assertEquals(c[1] + " " + c[2], body(response), c[0]);
			assertEquals(c[2], requestUri(), c[0]);
		}
		assertEquals(0, app.uris.stream().filter(u -> u.startsWith("/admin")).count());
	}

	/**
	 * Control: a path with nothing to normalize reaches its handler as sent,
	 * dots inside a name and ".." in the query included.
	 */
	@Test
	public void testANormalizedPathIsHandledAsSent() throws Exception {
		String[] uris = {
			"/app/x", "/app/a..b/x.html", "/app/x?next=/../admin/", "/app/page.jsp;jsessionid=1",
			"/app/;jsessionid=1", "/app/x%2e",
		};
		for (String uri : uris) {
			String response = exchange(uri);
			assertEquals("HTTP/1.1 200 OK", statusLine(response), uri);
			assertEquals("app " + uri, body(response), uri);
		}
		assertTrue(admin.uris.isEmpty());
	}

	/**
	 * A path that climbs above the root, or whose segment is "." or ".." only for
	 * some backends, is answered with 400 and reaches no handler. The same paths
	 * without the dots ("/app/x;x/admin/x") reach "/app/" as before.
	 */
	@Test
	public void testAPathThatCannotBeNormalizedIsABadRequest() throws Exception {
		String[] uris = {
			"/../app/x", "/app/../../app/x", "/%2e%2e/app/x",
			"/app/..;x/admin/x", "/app/.;x/admin/x", "/app/..%3Bx/admin/x",
			"/app/..%2Fadmin/x", "/app/..%5Cadmin/x", "/;x/admin/x",
		};
		for (String uri : uris) {
			String response = exchange(uri);
			assertTrue(statusLine(response).startsWith("HTTP/1.1 400 "), uri + ": " + statusLine(response));
			assertTrue(body(response).contains("400"), uri);
		}
		assertTrue(app.uris.isEmpty(), app.uris.toString());
		assertTrue(admin.uris.isEmpty(), admin.uris.toString());

		//control
		String response = exchange("/app/x;x/admin/x");
		assertEquals("HTTP/1.1 200 OK", statusLine(response));
		assertEquals("app /app/x;x/admin/x", body(response));
	}

	/**
	 * A request from a factory that does not normalize (the httpcore default)
	 * gets 400 for a path that is not normalized, rather than the service of the
	 * path as sent.
	 */
	@Test
	public void testAPathThatIsNotNormalizedIsABadRequestWhateverTheFactory() throws Exception {
		String request = "GET /app/../admin/x HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n";
		ScriptedSocket socket = new ScriptedSocket(request.getBytes(StandardCharsets.ISO_8859_1));
		ServerHttpConnection conn = new ServerHttpConnection(8192);
		conn.bind(socket);
		service.handleRequest(conn, new BasicHttpContext());
		String response = new String(socket.out.toByteArray(), StandardCharsets.UTF_8);
		assertTrue(statusLine(response).startsWith("HTTP/1.1 400 "), statusLine(response));
		assertTrue(app.uris.isEmpty());
		assertTrue(admin.uris.isEmpty());
	}
}
