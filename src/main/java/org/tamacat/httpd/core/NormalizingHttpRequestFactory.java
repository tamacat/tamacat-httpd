/*
 * Copyright (c) 2026 tamacat.org
 * All rights reserved.
 */
package org.tamacat.httpd.core;

import java.net.URI;

import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.HttpRequestFactory;
import org.apache.hc.core5.http.MethodNotSupportedException;
import org.apache.hc.core5.http.impl.io.DefaultClassicHttpRequestFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.tamacat.httpd.util.RequestPathNormalizer;

/**
 * <p>The request factory of the server. It creates the request as
 * {@link DefaultClassicHttpRequestFactory} does, with its path normalized (see
 * {@link RequestPathNormalizer}), so that the service is chosen, and the request
 * is filtered, handled, forwarded and logged, by the normalized path. A path that
 * cannot be normalized ("/../x", "/app/..;x/admin/x") is kept as sent, and
 * {@code TamacatHttpServerRequestHandler} answers it with 400.
 * <p>An origin-form request target is normalized before core5 parses it: core5
 * reads "//admin/x" as the authority "admin" and the path "/x", where the target
 * is the path "/admin/x" for Tomcat. A target that cannot be normalized and starts
 * with "//" is set as the path as sent, so that it is answered with 400 too.
 * @since 2.0
 */
public class NormalizingHttpRequestFactory implements HttpRequestFactory<ClassicHttpRequest> {

	static final Logger LOG = LoggerFactory.getLogger(NormalizingHttpRequestFactory.class);

	public static final NormalizingHttpRequestFactory INSTANCE = new NormalizingHttpRequestFactory();

	private final HttpRequestFactory<ClassicHttpRequest> delegate;

	public NormalizingHttpRequestFactory() {
		this(DefaultClassicHttpRequestFactory.INSTANCE);
	}

	/**
	 * @param delegate the factory that creates the request before its path is normalized
	 */
	public NormalizingHttpRequestFactory(HttpRequestFactory<ClassicHttpRequest> delegate) {
		this.delegate = delegate;
	}

	@Override
	public ClassicHttpRequest newHttpRequest(String method, String uri)
			throws MethodNotSupportedException {
		if (uri == null || !uri.startsWith("/")) {
			//absolute-form ("http://host/app/../x"): its path, as core5 parsed it
			return normalizePath(delegate.newHttpRequest(method, uri));
		}
		String normalized = RequestPathNormalizer.normalize(uri);
		if (normalized != null) {
			if (!normalized.equals(uri)) {
				LOG.debug("normalized the request path: " + uri + " -> " + normalized);
			}
			//a normalized path never starts with "//"
			return delegate.newHttpRequest(method, normalized);
		}
		if (!uri.startsWith("//")) {
			return delegate.newHttpRequest(method, uri);
		}
		ClassicHttpRequest request = delegate.newHttpRequest(method, "/");
		request.setPath(uri);
		return request;
	}

	@Override
	public ClassicHttpRequest newHttpRequest(String method, URI uri)
			throws MethodNotSupportedException {
		return normalizePath(delegate.newHttpRequest(method, uri));
	}

	private static ClassicHttpRequest normalizePath(ClassicHttpRequest request) {
		String path = request.getPath();
		String normalized = RequestPathNormalizer.normalize(path);
		if (normalized != null && !normalized.equals(path)) {
			LOG.debug("normalized the request path: " + path + " -> " + normalized);
			request.setPath(normalized);
		}
		return request;
	}
}
