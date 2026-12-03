/*
 * Copyright (c) 2011, tamacat.org
 * All rights reserved.
 */
package org.tamacat.httpd.core;

import org.tamacat.httpcore4.HttpRequest;
import org.tamacat.httpcore4.MethodNotSupportedException;
import org.tamacat.httpcore4.RequestLine;
import org.tamacat.httpcore4.impl.DefaultHttpRequestFactory;
import org.tamacat.httpcore4.message.BasicHttpEntityEnclosingRequest;
import org.tamacat.httpcore4.message.BasicHttpRequest;
import org.tamacat.httpcore4.message.BasicRequestLine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.tamacat.httpd.util.RequestPathNormalizer;
import org.tamacat.httpd.util.RequestUtils;

public class StandardHttpRequestFactory extends DefaultHttpRequestFactory {

	static final Logger LOG = LoggerFactory.getLogger(StandardHttpRequestFactory.class);

	static final String[] RFC2616_COMMON_METHODS = {
		"GET"
	};

	static final String[] RFC2616_ENTITY_ENC_METHODS = {
		"POST",
		"PUT"
	};

	static final String[] RFC2616_SPECIAL_METHODS = {
		"HEAD",
		"OPTIONS",
		"DELETE",
		"TRACE",
		"CONNECT"
	};

	public StandardHttpRequestFactory() {}

	static boolean isOneOf(final String[] methods, final String method) {
		for (int i = 0; i < methods.length; i++) {
			if (methods[i].equalsIgnoreCase(method)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * <p>Normalizes the path of the request URI (see {@link RequestPathNormalizer}),
	 * so that the service is chosen, and the request is filtered, handled,
	 * forwarded and logged, by the normalized path. A path that cannot be
	 * normalized ("/../x", "/app/..;x/admin/x") is kept as sent, and
	 * {@code DefaultHttpService} answers it with 400.
	 * @param requestline the request line, its URI in origin-form
	 * @since 1.6.1
	 */
	static RequestLine normalize(RequestLine requestline) {
		String uri = requestline.getUri();
		String normalized = RequestPathNormalizer.normalize(uri);
		if (normalized == null || normalized.equals(uri)) {
			return requestline;
		}
		LOG.debug("normalized the request path: " + uri + " -> " + normalized);
		return new BasicRequestLine(requestline.getMethod(), normalized,
			requestline.getProtocolVersion());
	}

	public HttpRequest newHttpRequest(RequestLine requestline)
			throws MethodNotSupportedException {
		if (requestline == null) {
			throw new IllegalArgumentException("Request line may not be null");
		}
		String method = requestline.getMethod();
		requestline = normalize(RequestUtils.getRequestLine(requestline));
		if (isOneOf(RFC2616_COMMON_METHODS, method)) {
			return new BasicHttpRequest(requestline);
		} else if (isOneOf(RFC2616_ENTITY_ENC_METHODS, method)) {
			return new BasicHttpEntityEnclosingRequest(requestline);
		} else if (isOneOf(RFC2616_SPECIAL_METHODS, method)) {
			return new BasicHttpRequest(requestline);
		} else {
			throw new MethodNotSupportedException(method +  " method not supported");
			//return new BasicHttpEntityEnclosingRequest(requestline);
		}
	}

	public HttpRequest newHttpRequest(final String method, String uri)
			throws MethodNotSupportedException {
		uri = RequestUtils.getRequestPathWithQuery(uri);
		String normalized = RequestPathNormalizer.normalize(uri);
		if (normalized != null) {
			uri = normalized;
		}
		if (isOneOf(RFC2616_COMMON_METHODS, method)) {
			return new BasicHttpRequest(method, uri);
		} else if (isOneOf(RFC2616_ENTITY_ENC_METHODS, method)) {
			return new BasicHttpEntityEnclosingRequest(method, uri);
		} else if (isOneOf(RFC2616_SPECIAL_METHODS, method)) {
			return new BasicHttpRequest(method, uri);
		} else {
			//return new BasicHttpEntityEnclosingRequest(method, uri);
			throw new MethodNotSupportedException(method +  " method not supported");
		}
	}
}
