/*
 * Copyright (c) 2026 tamacat.org
 * All rights reserved.
 */
package org.tamacat.httpd.handler;

import static org.junit.jupiter.api.Assertions.*;
import static org.tamacat.httpd.mock.ScriptedBackendServer.bodyFor;
import static org.tamacat.httpd.mock.ScriptedBackendServer.contentLength;

import java.net.InetAddress;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.tamacat.httpcore4.HttpRequest;
import org.tamacat.httpcore4.HttpResponse;
import org.tamacat.httpcore4.HttpVersion;
import org.tamacat.httpcore4.message.BasicHttpRequest;
import org.tamacat.httpcore4.protocol.HttpContext;
import org.tamacat.httpcore4.util.EntityUtils;
import org.tamacat.httpd.config.DefaultReverseUrl;
import org.tamacat.httpd.config.ServerConfig;
import org.tamacat.httpd.config.ServiceType;
import org.tamacat.httpd.config.ServiceUrl;
import org.tamacat.httpd.core.ClientHttpConnection;
import org.tamacat.httpd.core.DefaultWorker;
import org.tamacat.httpd.mock.HttpObjectFactory;
import org.tamacat.httpd.mock.ScriptedBackendServer;
import org.tamacat.httpd.util.RequestUtils;

/**
 * <p>A request whose path is not normalized is answered with 404 and never
 * reaches the backend. The backend would resolve the dot segments itself, so
 * "/test/../admin/x" would leave the reverse path "/examples/" - with an
 * embedded Tomcat it reached another webapp of the same Tomcat. In the server
 * StandardHttpRequestFactory normalizes the path before the service is chosen
 * (DefaultHttpServicePathNormalizationTest); this is the check behind it.
 */
public class ReverseProxyHandlerDotSegmentTest {

	ScriptedBackendServer backend;
	final List<ClientHttpConnection> backendConns = new ArrayList<>(); //DefaultWorker.backendConns

	@AfterEach
	public void tearDown() throws Exception {
		for (ClientHttpConnection conn : backendConns) {
			conn.shutdown();
		}
		if (backend != null) {
			backend.close();
		}
	}

	ReverseProxyHandler handler() throws Exception {
		Properties props = new Properties();
		props.setProperty("ServerName", "tamacat-test");
		props.setProperty("BackEndSocketTimeout", "3000");
		ServiceUrl serviceUrl = new ServiceUrl(new ServerConfig(props));
		serviceUrl.setPath("/test/");
		serviceUrl.setType(ServiceType.REVERSE);
		serviceUrl.setHost(new URL("http://localhost/test/"));
		DefaultReverseUrl reverseUrl = new DefaultReverseUrl(serviceUrl);
		reverseUrl.setReverse(new URL("http://127.0.0.1:" + backend.getPort() + "/examples/"));
		serviceUrl.setReverseUrl(reverseUrl);
		ReverseProxyHandler handler = new ReverseProxyHandler();
		handler.setServiceUrl(serviceUrl);
		return handler;
	}

	HttpResponse exchange(ReverseProxyHandler handler, String path) throws Exception {
		HttpContext context = HttpObjectFactory.createHttpContext();
		context.setAttribute(DefaultWorker.HTTP_OUT_CONN, backendConns);
		context.setAttribute(RequestUtils.REMOTE_ADDRESS, InetAddress.getLoopbackAddress());
		HttpRequest request = new BasicHttpRequest("GET", path, HttpVersion.HTTP_1_1);
		request.setHeader("Host", "localhost");
		HttpResponse response = HttpObjectFactory.createHttpResponse(200, "OK");
		handler.handle(request, response, context);
		return response;
	}

	@Test
	@Timeout(value = 30, unit = TimeUnit.SECONDS)
	public void testDotDotSegmentIsAnsweredWith404AndNotForwarded() throws Exception {
		backend = new ScriptedBackendServer((connectionNo, requestNo, requestLine) ->
			contentLength(bodyFor(connectionNo, requestNo, requestLine)));
		ReverseProxyHandler handler = handler();

		for (String path : new String[] {
				"/test/../admin/x", "/test/%2e%2e/admin/x", "/test/..;/admin/x",
				"/test/./x.html", "/test//x.html"}) {
			assertEquals(404, exchange(handler, path).getStatusLine().getStatusCode(), path);
		}

		//control: an ordinary request is forwarded, and it is the backend's first
		//connection - none of the requests above opened one
		HttpResponse response = exchange(handler, "/test/a..b/x.html");
		assertEquals(200, response.getStatusLine().getStatusCode());
		assertEquals(bodyFor(1, 1, "GET /examples/a..b/x.html HTTP/1.1"),
			EntityUtils.toString(response.getEntity()));
		assertEquals(1, backend.getConnectionCount());
	}
}
