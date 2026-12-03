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

import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpRequestFactory;
import org.apache.hc.core5.http.impl.io.DefaultClassicHttpRequestFactory;
import org.apache.hc.core5.http.impl.io.HttpService;
import org.apache.hc.core5.http.io.HttpRequestHandler;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.http.protocol.HttpCoreContext;
import org.apache.hc.core5.http.protocol.ResponseContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tamacat.httpd.core.HttpProcessorBuilder;
import org.tamacat.httpd.core.KeepAliveConnReuseStrategy;
import org.tamacat.httpd.core.NormalizingHttpRequestFactory;
import org.tamacat.httpd.core.ServerHttpConnection;

/**
 * <p>The request path is normalized before the service is chosen: a raw request
 * goes through the connection, the request factory, core5's HttpService and the
 * request handler, as it does in the server, to two services "/app/" and
 * "/admin/". "/app/../admin/x" is the "/admin/" service and its handler gets
 * "/admin/x"; before, "/app/" got it and the backend resolved the "..". A path
 * that cannot be normalized is answered with 400 and reaches no handler.
 */
public class TamacatHttpServerRequestHandlerPathNormalizationTest {

	HttpService service;
	Recording app;
	Recording admin;

	static class Recording implements HttpRequestHandler {
		final String name;
		final List<String> uris = new ArrayList<>();

		Recording(String name) {
			this.name = name;
		}

		@Override
		public void handle(ClassicHttpRequest request, ClassicHttpResponse response, HttpContext context) {
			String uri = request.getRequestUri();
			uris.add(uri);
			response.setCode(200);
			response.setEntity(new StringEntity(name + " " + uri, ContentType.TEXT_PLAIN));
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
		app = new Recording("app");
		admin = new Recording("admin");
		UriHttpRequestHandlerMapper mapper = new UriHttpRequestHandlerMapper();
		mapper.register("/app/*", app);
		mapper.register("/admin/*", admin);
		service = new HttpService(
			new HttpProcessorBuilder().addInterceptor(new ResponseContent()).build(),
			new TamacatHttpServerRequestHandler(mapper),
			new KeepAliveConnReuseStrategy(), null);
	}

	/** Sends one request as raw bytes and returns the raw response. */
	String exchange(String uri, HttpRequestFactory<ClassicHttpRequest> factory) throws Exception {
		String request = "GET " + uri + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n";
		ScriptedSocket socket = new ScriptedSocket(request.getBytes(StandardCharsets.ISO_8859_1));
		ServerHttpConnection conn = new ServerHttpConnection(8192, factory);
		conn.bind(socket);
		service.handleRequest(conn, HttpCoreContext.create());
		return new String(socket.out.toByteArray(), StandardCharsets.UTF_8);
	}

	String exchange(String uri) throws Exception {
		return exchange(uri, NormalizingHttpRequestFactory.INSTANCE);
	}

	static String statusLine(String response) {
		return response.substring(0, response.indexOf("\r\n"));
	}

	static String body(String response) {
		return response.substring(response.indexOf("\r\n\r\n") + 4);
	}

	/** The service and the handler have the normalized path; the query is kept as sent. */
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
			"/../app/x", "/app/../../app/x", "/%2e%2e/app/x", "//../app/x",
			"/app/..;x/admin/x", "/app/.;x/admin/x", "/app/..%3Bx/admin/x",
			"/app/..%2Fadmin/x", "/app/..%5Cadmin/x", "/app/..\\admin/x", "/;x/admin/x",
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
	 * A request from a factory that does not normalize (core5's default) gets 400
	 * for a path that is not normalized, rather than the service of the path as sent.
	 */
	@Test
	public void testAPathThatIsNotNormalizedIsABadRequestWhateverTheFactory() throws Exception {
		String response = exchange("/app/../admin/x", DefaultClassicHttpRequestFactory.INSTANCE);
		assertTrue(statusLine(response).startsWith("HTTP/1.1 400 "), statusLine(response));
		assertTrue(app.uris.isEmpty());
		assertTrue(admin.uris.isEmpty());
	}
}
