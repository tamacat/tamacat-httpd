/*
 * Copyright (c) 2026 tamacat.org
 * All rights reserved.
 */
package org.tamacat.httpd.core;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;

import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.impl.io.DefaultClassicHttpRequestFactory;
import org.junit.jupiter.api.Test;

public class NormalizingHttpRequestFactoryTest {

	final NormalizingHttpRequestFactory factory = NormalizingHttpRequestFactory.INSTANCE;

	/**
	 * The request is created with its path normalized, so everything after it - the
	 * choice of the service included - sees the normalized path. A path that cannot
	 * be normalized is kept as sent (TamacatHttpServerRequestHandler answers it with
	 * 400), and so is a path with nothing to normalize.
	 */
	@Test
	public void testNewHttpRequestNormalizesThePath() throws Exception {
		String[][] cases = {
			//sent                               path
			{"/app/../admin/x?q=/../",           "/admin/x?q=/../"},
			{"/app/%2e%2e/admin/x",              "/admin/x"},
			{"/app//x",                          "/app/x"},
			{"///admin/x",                       "/admin/x"},
			{"/../x",                            "/../x"},
			{"/app/..;x/admin/x",                "/app/..;x/admin/x"},
			{"/app/a..b/x.html",                 "/app/a..b/x.html"},
			{"/app/x?a=b",                       "/app/x?a=b"},
		};
		for (String[] c : cases) {
			for (String method : new String[] {"GET", "POST"}) {
				ClassicHttpRequest request = factory.newHttpRequest(method, c[0]);
				assertEquals(c[1], request.getPath(), c[0]);
				assertEquals(c[1], request.getRequestUri(), c[0]);
				assertNull(request.getAuthority(), c[0]);
				assertEquals(method, request.getMethod());
			}
		}
	}

	/**
	 * core5 reads an origin-form target that starts with "//" as an authority and a
	 * path; the target is normalized before core5 parses it, so "//admin/x" is the
	 * path "/admin/x". A target that cannot be normalized is kept as the path, so
	 * that it is answered with 400.
	 */
	@Test
	public void testATargetThatStartsWithTwoSlashesIsAPath() throws Exception {
		//control: what core5 does with it
		ClassicHttpRequest core5 = DefaultClassicHttpRequestFactory.INSTANCE.newHttpRequest("GET", "//admin/x");
		assertEquals("/x", core5.getPath());
		assertEquals("admin", core5.getAuthority().getHostName());

		ClassicHttpRequest request = factory.newHttpRequest("GET", "//admin/x");
		assertEquals("/admin/x", request.getPath());
		assertNull(request.getAuthority());

		ClassicHttpRequest refused = factory.newHttpRequest("GET", "//../x");
		assertEquals("//../x", refused.getPath());
		assertNull(refused.getAuthority());
	}

	/** The path of an absolute-form target is normalized; its authority is kept. */
	@Test
	public void testAnAbsoluteFormTargetHasItsPathNormalized() throws Exception {
		ClassicHttpRequest request = factory.newHttpRequest("GET", "http://localhost/app/../admin/x?q=1");
		assertEquals("/admin/x?q=1", request.getPath());
		assertEquals("localhost", request.getAuthority().getHostName());
		assertEquals("http", request.getScheme());

		assertEquals("/admin/x", factory.newHttpRequest("GET", "http://localhost//admin/x").getPath());
		assertEquals("/../x", factory.newHttpRequest("GET", "http://localhost/../x").getPath());
		assertEquals("/admin/x", factory.newHttpRequest("GET", new URI("http://localhost/app/./../admin/x")).getPath());
		assertEquals("*", factory.newHttpRequest("OPTIONS", "*").getPath());
	}
}
