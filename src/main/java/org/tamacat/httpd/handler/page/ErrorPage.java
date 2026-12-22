/*
 * Copyright (c) 2026, tamacat.org
 * All rights reserved.
 */
package org.tamacat.httpd.handler.page;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.tamacat.httpcore4.HttpRequest;
import org.tamacat.httpcore4.HttpResponse;
import org.tamacat.httpd.core.HttpStatus;
import org.tamacat.httpd.exception.HttpException;
import org.tamacat.httpd.util.HtmlUtils;

/**
 * <p>The HTTP error page. It returns a fixed HTML file as it is, without any
 * template processing: the file's content is never evaluated and nothing from
 * the request is written into it.
 *
 * <p>The file is looked up in this order, for the status code of the error:
 * <ol>
 *   <li>{@code error<status code>.html} (for example {@code error404.html})</li>
 *   <li>{@code error.html}</li>
 *   <li>the HTML built into this class, showing the status code and the reason phrase</li>
 * </ol>
 *
 * <p>The files are read from the directory set by {@value #ERROR_PAGE_DIR} in
 * {@code application.properties}. Without that key they are read from
 * {@value #DEFAULT_CLASSPATH_DIR} in the classpath, where the jar ships the
 * pages for 400, 401, 403, 404, 405, 416, 500, 502, 503 and 504. When the
 * key is set, only that directory is used: a missing file falls back to
 * {@code error.html} in the same directory and then to the built-in HTML,
 * never to the pages in the classpath.
 *
 * <p>The files are read as UTF-8 for every error, so a changed file takes
 * effect without a restart.
 *
 * @since 1.7
 */
public class ErrorPage {

	static final Logger LOG = LoggerFactory.getLogger(ErrorPage.class);

	/** The key in {@code application.properties} for the directory of the error pages. */
	public static final String ERROR_PAGE_DIR = "error.page.dir";

	/** The classpath directory of the error pages when {@value #ERROR_PAGE_DIR} is not set. */
	public static final String DEFAULT_CLASSPATH_DIR = "error-pages/";

	static final String DEFAULT_ERROR_FILE = "error.html";

	protected final Path dir;
	protected final ClassLoader loader;

	public ErrorPage() {
		this(new Properties(), null);
	}

	/**
	 * @param props the properties that may hold {@value #ERROR_PAGE_DIR}.
	 * @param loader the class loader for the pages in the classpath;
	 *        {@code null} uses the class loader of this class.
	 */
	public ErrorPage(Properties props, ClassLoader loader) {
		this.loader = loader != null ? loader : ErrorPage.class.getClassLoader();
		String value = props != null ? props.getProperty(ERROR_PAGE_DIR) : null;
		if (value != null && !value.trim().isEmpty()) {
			this.dir = Paths.get(value.trim());
			if (!Files.isDirectory(dir)) {
				LOG.warn(ERROR_PAGE_DIR + "=" + value + " is not a directory; the built-in error page is used");
			}
		} else {
			this.dir = null;
		}
	}

	/**
	 * <p>Set the status of the response from the exception, and returns the
	 * HTML of the error page.
	 */
	public String getErrorPage(HttpRequest request, HttpResponse response, HttpException exception) {
		HttpStatus status = exception.getHttpStatus();
		response.setStatusCode(status.getStatusCode());
		response.setReasonPhrase(status.getReasonPhrase());
		if (LOG.isTraceEnabled() && status.isServerError()) {
			LOG.trace(String.valueOf(exception));
		}
		String html = read("error" + status.getStatusCode() + ".html");
		if (html == null) {
			html = read(DEFAULT_ERROR_FILE);
		}
		if (html == null) {
			html = getDefaultErrorHtml(status);
		}
		return html;
	}

	/**
	 * <p>Returns the content of the file, or {@code null} if there is no such
	 * file or it cannot be read.
	 */
	protected String read(String fileName) {
		if (dir != null) {
			Path file = dir.resolve(fileName);
			if (!Files.isRegularFile(file)) {
				return null;
			}
			try {
				return Files.readString(file, StandardCharsets.UTF_8);
			} catch (IOException e) {
				LOG.warn("Cannot read the error page " + file + ": " + e.getMessage());
				return null;
			}
		}
		try (InputStream in = loader.getResourceAsStream(DEFAULT_CLASSPATH_DIR + fileName)) {
			if (in == null) {
				return null;
			}
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			LOG.warn("Cannot read the error page " + DEFAULT_CLASSPATH_DIR + fileName + ": " + e.getMessage());
			return null;
		}
	}

	/**
	 * <p>Returns the built-in HTML of the error page.
	 */
	protected String getDefaultErrorHtml(HttpStatus status) {
		String errorMessage = HtmlUtils.escapeHtml(
			status.getStatusCode() + " " + status.getReasonPhrase());
		StringBuilder html = new StringBuilder();
		html.append("<!DOCTYPE html>");
		html.append("<html><head><meta charset=\"UTF-8\" />");
		html.append("<title>").append(errorMessage).append("</title>");
		html.append("</head><body>");
		html.append("<h1>").append(errorMessage).append("</h1>");
		html.append("</body></html>");
		return html.toString();
	}
}
