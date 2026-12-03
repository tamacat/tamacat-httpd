/*
 * Copyright (c) 2026 tamacat.org
 * All rights reserved.
 */
package org.tamacat.httpd.util;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * <p>Normalizes the path of a request URI the way Tomcat does before it maps a
 * request: {@code "//"} is merged, and {@code "."} and {@code ".."} segments are
 * resolved ({@code %2e} counts as a dot). A path that climbs above the root is
 * refused.
 * <p>tamacat-httpd chooses the service by the request path, and a backend
 * resolves dot segments and merges slashes itself. Without normalization
 * "/app/../admin/x" matched the "/app/" service and reached the "/admin" webapp
 * of the same Tomcat, past any filter configured for "/admin/". The normalized
 * path is the one the service is chosen by and the one the backend gets.
 * <p>Unlike Tomcat, a segment that is {@code "."} or {@code ".."} only for some
 * backends is refused instead of resolved: path parameters ({@code ..;x},
 * {@code .%3Bx}) and {@code "\"}, {@code %2F} or {@code %5C} used as a
 * separator ({@code ..%2Fx}). So is a non-last segment that is empty once
 * Tomcat drops its path parameters ({@code "/;x/admin/x"} is "/admin/x" for
 * Tomcat). Other percent-escapes, the query and the fragment are kept as sent.
 * A trailing {@code "."} or {@code ".."} segment leaves a trailing {@code "/"},
 * as in RFC 3986 ("/app/x/.." is "/app/"), where Tomcat leaves none.
 * @since 1.5.3
 */
public final class RequestPathNormalizer {

	private RequestPathNormalizer() {}

	/** Separators some backends decode or treat as "/" inside a segment: "\", "%2F" and "%5C". */
	private static final Pattern OTHER_SEPARATOR = Pattern.compile("\\\\|%2[fF]|%5[cC]");

	/** Path parameters from ";" (or "%3B") to the end of a segment: Tomcat drops them, so "..;x" is "..". */
	private static final Pattern PATH_PARAMETERS = Pattern.compile("(;|%3[bB]).*", Pattern.DOTALL);

	/** A percent-encoded ".", which is a "." (RFC 3986, 2.3) and which Tomcat decodes before it normalizes. */
	private static final Pattern ENCODED_DOT = Pattern.compile("%2[eE]");

	private enum Kind {
		/** An ordinary segment, kept as sent. */
		NAME,
		/** An empty segment: merged with the next one ("//" is "/"). */
		EMPTY,
		/** "." or "%2e". */
		DOT,
		/** "..", "%2e%2e" or any mix. */
		DOT_DOT,
		/** A "." or ".." for some backends only. */
		AMBIGUOUS
	}

	/**
	 * <p>Returns the request URI with its path normalized, the same instance when
	 * there is nothing to normalize, or {@code null} when the path cannot be
	 * normalized: it climbs above the root ({@code "/../x"}), or one of its
	 * segments is a {@code "."} or {@code ".."} for some backends only
	 * ({@code "/app/..;x/admin/x"}). A URI that does not start with {@code "/"}
	 * ({@code "*"}, an authority) is returned as it is.
	 * @param requestUri the request URI (path and query) as the client sent it
	 */
	public static String normalize(String requestUri) {
		if (requestUri == null || !requestUri.startsWith("/")) {
			return requestUri;
		}
		int end = pathEnd(requestUri);
		String path = requestUri.substring(0, end);
		if (path.indexOf('.') < 0 && path.indexOf('%') < 0
				&& path.indexOf(';') < 0 && path.indexOf("//") < 0) {
			return requestUri;
		}
		String[] segments = path.substring(1).split("/", -1);
		Kind[] kinds = new Kind[segments.length];
		boolean changed = false;
		for (int i = 0; i < segments.length; i++) {
			boolean last = i == segments.length - 1;
			kinds[i] = kind(segments[i], last);
			switch (kinds[i]) {
			case AMBIGUOUS:
				return null;
			case DOT:
			case DOT_DOT:
				changed = true;
				break;
			case EMPTY:
				//an empty last segment is the trailing "/" of the path
				changed |= !last;
				break;
			default:
			}
		}
		if (!changed) {
			return requestUri;
		}
		List<String> names = new ArrayList<>();
		for (int i = 0; i < segments.length; i++) {
			if (kinds[i] == Kind.NAME) {
				names.add(segments[i]);
			} else if (kinds[i] == Kind.DOT_DOT) {
				if (names.isEmpty()) {
					return null; //above the root
				}
				names.remove(names.size() - 1);
			}
			//EMPTY and DOT add nothing
		}
		StringBuilder normalized = new StringBuilder(requestUri.length());
		for (String name : names) {
			normalized.append('/').append(name);
		}
		if (normalized.length() == 0 || kinds[kinds.length - 1] != Kind.NAME) {
			normalized.append('/');
		}
		return normalized.append(requestUri, end, requestUri.length()).toString();
	}

	/**
	 * <p>Tells whether the path of the request URI is normalized: {@link #normalize(String)}
	 * would return it unchanged.
	 * @param requestUri the request URI (path and query)
	 */
	public static boolean isNormalized(String requestUri) {
		return requestUri != null && requestUri.equals(normalize(requestUri));
	}

	/** The end of the path: the first "?" or "#", or the end of the URI. */
	private static int pathEnd(String requestUri) {
		int end = requestUri.length();
		int query = requestUri.indexOf('?');
		if (query >= 0) {
			end = query;
		}
		int fragment = requestUri.indexOf('#');
		if (fragment >= 0 && fragment < end) {
			end = fragment;
		}
		return end;
	}

	private static Kind kind(String segment, boolean last) {
		if (segment.isEmpty()) {
			return Kind.EMPTY;
		}
		if (segment.indexOf('.') < 0 && segment.indexOf('%') < 0 && segment.indexOf(';') < 0) {
			return Kind.NAME;
		}
		String dots = decodeDots(segment);
		if (".".equals(dots)) {
			return Kind.DOT;
		}
		if ("..".equals(dots)) {
			return Kind.DOT_DOT;
		}
		for (String part : OTHER_SEPARATOR.split(segment, -1)) {
			String name = decodeDots(PATH_PARAMETERS.matcher(part).replaceFirst(""));
			if (".".equals(name) || "..".equals(name)) {
				return Kind.AMBIGUOUS;
			}
		}
		//Tomcat drops ";x" and merges the "//" it leaves: "/;x/admin/x" is "/admin/x".
		//The last segment may be one ("/app/;jsessionid=..." from URL rewriting).
		if (!last && PATH_PARAMETERS.matcher(segment).replaceFirst("").isEmpty()) {
			return Kind.AMBIGUOUS;
		}
		return Kind.NAME;
	}

	private static String decodeDots(String segment) {
		return segment.indexOf('%') < 0 ? segment : ENCODED_DOT.matcher(segment).replaceAll(".");
	}
}
