/*
 * Copyright (c) 2026 tamacat.org
 * All rights reserved.
 */
package org.tamacat.httpd.util;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

public class RequestPathNormalizerTest {

	/**
	 * Dot segments and "//" are resolved as Tomcat resolves them ("//" is merged
	 * first, so "/a//../b" is "/b"). A trailing "." or ".." leaves a trailing "/"
	 * (RFC 3986).
	 */
	@Test
	public void testNormalizesDotSegmentsAndEmptySegments() {
		String[][] cases = {
			//sent                          normalized
			{"/a/./b",                      "/a/b"},
			{"/a/../b",                     "/b"},
			{"/app/../admin/x",             "/admin/x"},
			{"/a/b/../../c",                "/c"},
			{"/a//b",                       "/a/b"},
			{"//admin/x",                   "/admin/x"},
			{"/a/b//",                      "/a/b/"},
			{"//",                          "/"},
			{"/a//../b",                    "/b"},
			{"/a/.//b",                     "/a/b"},
			{"/a/b/..",                     "/a/"},
			{"/a/b/.",                      "/a/b/"},
			{"/a/..",                       "/"},
			{"/.",                          "/"},
			{"/./",                         "/"},
			{"/a/%2e%2e/b",                 "/b"},
			{"/a/%2E%2e/b",                 "/b"},
			{"/a/.%2e/b",                   "/b"},
			{"/a/%2e/b",                    "/a/b"},
			{"/app;x/../admin",             "/admin"},
			{"/a/../b?x=/../y#/../z",       "/b?x=/../y#/../z"},
			{"/a/../b#f?x",                 "/b#f?x"},
			{"/a/../b%20c%2Fd%3Be",         "/b%20c%2Fd%3Be"},
			{"/a/../b/;jsessionid=1",       "/b/;jsessionid=1"},
		};
		for (String[] c : cases) {
			assertEquals(c[1], RequestPathNormalizer.normalize(c[0]), c[0]);
			assertTrue(RequestPathNormalizer.isNormalized(c[1]), c[1]);
			assertFalse(RequestPathNormalizer.isNormalized(c[0]), c[0]);
		}
	}

	/**
	 * A path with nothing to normalize is returned as the same instance: dots
	 * inside a name, a trailing "/", path parameters on a name or on the last
	 * segment, other escapes, and dots in the query or the fragment.
	 */
	@Test
	public void testKeepsANormalizedPath() {
		String[] uris = {
			"/", "/a", "/a/b", "/a/b/", "/a..b/x.html", "/a/...", "/a/.hidden",
			"/a/x.", "/a/..x", "/a/%2e%2ex", "/a/x%2e", "/a%2Fb", "/a%2F%2Fb", "/a\\b",
			"/a/b?x=/../y", "/a/b?x=..", "/a/b#/../y", "/a/b?x=//y",
			"/app/;jsessionid=1", "/app/page.jsp;jsessionid=1", "/a;x/b", "/a/b;x=..",
			"/a/%3Bx", "/a/x%3B",
			"*", "http://localhost/a/../b", "", "a/../b",
		};
		for (String uri : uris) {
			assertSame(uri, RequestPathNormalizer.normalize(uri), uri);
			assertTrue(RequestPathNormalizer.isNormalized(uri), uri);
		}
		assertNull(RequestPathNormalizer.normalize(null));
		assertFalse(RequestPathNormalizer.isNormalized(null));
	}

	/**
	 * A path that climbs above the root cannot be normalized (Tomcat answers it
	 * with 400), nor can a segment that is "." or ".." only for some backends: with
	 * path parameters, or with "\", "%2F" or "%5C" as a separator. Each is paired
	 * with a normalizable or normalized form that differs only there, so an
	 * implementation that refused every ";" or every escape would fail too.
	 */
	@Test
	public void testRefusesAPathItCannotNormalize() {
		String[][] pairs = {
			//refused                     normalized
			{"/..",                       "/a/.."},
			{"/../x",                     "/a/../x"},
			{"/a/../..",                  "/a/b/../.."},
			{"/a/../../b",                "/a/b/../../c"},
			{"/%2e%2e/x",                 "/%2e/x"},
			{"/./../x",                   "/./x"},
			{"/a/..;x/b",                 "/a/..x;x/b"},
			{"/a/..;/b",                  "/a/a..;/b"},
			{"/a/.;x/b",                  "/a/x.;x/b"},
			{"/a/%2e%2e;jsessionid=1/b",  "/a/x;jsessionid=1/b"},
			{"/a/..%3Bx/b",               "/a/x%3Bx/b"},
			{"/a/..%2Fb",                 "/a/x%2Fb"},
			{"/a/.%2fb",                  "/a/x%2fb"},
			{"/a/..%5Cb",                 "/a/x%5Cb"},
			{"/a/..\\b",                  "/a/x\\b"},
			{"/a/x\\..\\b",               "/a/x\\..x\\b"},
			{"/a/x%2F..",                 "/a/x%2F..x"},
			{"/;x/admin/x",               "/x;x/admin/x"},
			{"/a/%3Bx/b",                 "/a/b/%3Bx"},
		};
		for (String[] pair : pairs) {
			assertNull(RequestPathNormalizer.normalize(pair[0]), pair[0]);
			assertFalse(RequestPathNormalizer.isNormalized(pair[0]), pair[0]);
			assertNotNull(RequestPathNormalizer.normalize(pair[1]), pair[1]);
		}
		//the query and the fragment are not part of the path
		assertNull(RequestPathNormalizer.normalize("/../x?a=b"));
		assertEquals("/x?a=/../..", RequestPathNormalizer.normalize("/a/../x?a=/../.."));
	}
}
