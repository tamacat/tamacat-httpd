package org.tamacat.httpd.filter;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.tamacat.httpcore4.HttpResponse;
import org.tamacat.httpcore4.HttpVersion;
import org.tamacat.httpcore4.ProtocolVersion;
import org.tamacat.httpcore4.entity.BasicHttpEntity;
import org.tamacat.httpcore4.message.BasicHttpRequest;
import org.tamacat.httpcore4.message.BasicHttpResponse;
import org.tamacat.httpcore4.protocol.HTTP;
import org.tamacat.httpcore4.protocol.HttpCoreContext;

public class HttpResponseConnControlTest {

	HttpResponseConnControl control = new HttpResponseConnControl();

	static BasicHttpEntity entity(long length, boolean chunked) {
		BasicHttpEntity entity = new BasicHttpEntity();
		entity.setContentLength(length);
		entity.setChunked(chunked);
		return entity;
	}

	static HttpResponse response(ProtocolVersion ver, int status, BasicHttpEntity entity) {
		HttpResponse response = new BasicHttpResponse(ver, status, "Reason");
		if (entity != null) {
			response.setEntity(entity);
		}
		return response;
	}

	static HttpCoreContext context(ProtocolVersion ver, String connection) {
		BasicHttpRequest request = new BasicHttpRequest("GET", "/", ver);
		if (connection != null) {
			request.setHeader(HTTP.CONN_DIRECTIVE, connection);
		}
		HttpCoreContext context = HttpCoreContext.create();
		context.setAttribute(HttpCoreContext.HTTP_REQUEST, request);
		return context;
	}

	String process(HttpResponse response, HttpCoreContext context) throws Exception {
		control.process(response, context);
		return response.getFirstHeader(HTTP.CONN_DIRECTIVE) == null
			? null : response.getFirstHeader(HTTP.CONN_DIRECTIVE).getValue();
	}

	// ResponseContent writes neither Content-Length nor Transfer-Encoding for
	// this entity, so only closing the connection ends the body. Before the fix
	// the HTTP/1.1 check answered keep-alive first and the client waited for
	// the end of the body.
	@Test
	public void testHttp11UndelimitedBodyClosesTheConnection() throws Exception {
		assertEquals(HTTP.CONN_CLOSE, process(
			response(HttpVersion.HTTP_1_1, 200, entity(-1, false)),
			context(HttpVersion.HTTP_1_1, null)));
	}

	@Test
	public void testHttp11UndelimitedBodyClosesEvenIfTheClientAsksForKeepAlive() throws Exception {
		assertEquals(HTTP.CONN_CLOSE, process(
			response(HttpVersion.HTTP_1_1, 200, entity(-1, false)),
			context(HttpVersion.HTTP_1_1, HTTP.CONN_KEEP_ALIVE)));
	}

	@Test
	public void testHttp11ChunkedBodyKeepsAlive() throws Exception {
		assertEquals(HTTP.CONN_KEEP_ALIVE, process(
			response(HttpVersion.HTTP_1_1, 200, entity(-1, true)),
			context(HttpVersion.HTTP_1_1, null)));
	}

	@Test
	public void testHttp11ContentLengthBodyKeepsAlive() throws Exception {
		assertEquals(HTTP.CONN_KEEP_ALIVE, process(
			response(HttpVersion.HTTP_1_1, 200, entity(10, false)),
			context(HttpVersion.HTTP_1_1, null)));
		assertEquals(HTTP.CONN_KEEP_ALIVE, process(
			response(HttpVersion.HTTP_1_1, 200, entity(0, false)),
			context(HttpVersion.HTTP_1_1, null)));
	}

	@Test
	public void testHttp10ChunkedBodyCloses() throws Exception {
		assertEquals(HTTP.CONN_CLOSE, process(
			response(HttpVersion.HTTP_1_0, 200, entity(-1, true)),
			context(HttpVersion.HTTP_1_0, null)));
	}

	@Test
	public void testHttp10ContentLengthBodyFollowsTheRequest() throws Exception {
		assertEquals(HTTP.CONN_CLOSE, process(
			response(HttpVersion.HTTP_1_0, 200, entity(10, false)),
			context(HttpVersion.HTTP_1_0, null)));
		assertEquals(HTTP.CONN_KEEP_ALIVE, process(
			response(HttpVersion.HTTP_1_0, 200, entity(10, false)),
			context(HttpVersion.HTTP_1_0, HTTP.CONN_KEEP_ALIVE)));
	}

	@Test
	public void testStatusThatAlwaysCloses() throws Exception {
		assertEquals(HTTP.CONN_CLOSE, process(
			response(HttpVersion.HTTP_1_1, 503, entity(10, false)),
			context(HttpVersion.HTTP_1_1, HTTP.CONN_KEEP_ALIVE)));
	}

	@Test
	public void testExplicitCloseIsKept() throws Exception {
		HttpResponse response = response(HttpVersion.HTTP_1_1, 200, entity(10, false));
		response.setHeader(HTTP.CONN_DIRECTIVE, HTTP.CONN_CLOSE);
		assertEquals(HTTP.CONN_CLOSE, process(response, context(HttpVersion.HTTP_1_1, null)));
	}

	@Test
	public void testNoEntityFollowsTheRequest() throws Exception {
		assertEquals(HTTP.CONN_CLOSE, process(
			response(HttpVersion.HTTP_1_1, 204, null),
			context(HttpVersion.HTTP_1_1, HTTP.CONN_CLOSE)));
		assertNull(process(
			response(HttpVersion.HTTP_1_1, 204, null),
			context(HttpVersion.HTTP_1_1, null)));
	}
}
