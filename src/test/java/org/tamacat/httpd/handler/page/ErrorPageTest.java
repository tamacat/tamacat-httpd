package org.tamacat.httpd.handler.page;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tamacat.httpcore4.HttpRequest;
import org.tamacat.httpcore4.HttpResponse;
import org.tamacat.httpd.core.BasicHttpStatus;
import org.tamacat.httpd.exception.HttpException;
import org.tamacat.httpd.mock.HttpObjectFactory;

public class ErrorPageTest {

	// Text that a template engine would rewrite or reject. The error page must return it unchanged.
	static final String TEMPLATE_LOOKING_HTML =
		"<html><body><p th:text=\"${T(java.lang.Runtime).getRuntime()}\">x</p>"
		+ "<p>${url} #{msg} [[${method}]] $!{q}</p>\u65e5\u672c\u8a9e</body></html>";

	HttpRequest request = HttpObjectFactory.createHttpRequest("GET", "/missing?q=<script>");

	HttpResponse response() {
		return HttpObjectFactory.createHttpResponse(200, "OK");
	}

	static Properties dir(Path dir) {
		Properties props = new Properties();
		props.setProperty(ErrorPage.ERROR_PAGE_DIR, dir.toString());
		return props;
	}

	static String classpathPage(String name) throws Exception {
		try (InputStream in = ErrorPage.class.getClassLoader().getResourceAsStream("error-pages/" + name)) {
			assertNotNull(in, "error-pages/" + name + " must be in the classpath");
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	@Test
	public void testBundledPageWhenNoDirIsSet() throws Exception {
		HttpResponse response = response();
		String html = new ErrorPage().getErrorPage(request, response,
			new HttpException(BasicHttpStatus.SC_NOT_FOUND));

		assertEquals(classpathPage("error404.html"), html);
		assertTrue(html.contains("<h1>404 Not Found</h1>"));
		assertEquals(404, response.getStatusLine().getStatusCode());
		assertEquals("Not Found", response.getStatusLine().getReasonPhrase());
	}

	@Test
	public void testBundledPagesForEveryShippedStatus() throws Exception {
		ErrorPage page = new ErrorPage(new Properties(), null);
		BasicHttpStatus[] shipped = {
			BasicHttpStatus.SC_BAD_REQUEST, BasicHttpStatus.SC_UNAUTHORIZED,
			BasicHttpStatus.SC_FORBIDDEN, BasicHttpStatus.SC_NOT_FOUND,
			BasicHttpStatus.SC_METHOD_NOT_ALLOWED, BasicHttpStatus.SC_REQUESTED_RANGE_NOT_SATISFIABLE,
			BasicHttpStatus.SC_INTERNAL_SERVER_ERROR, BasicHttpStatus.SC_BAD_GATEWAY,
			BasicHttpStatus.SC_SERVICE_UNAVAILABLE, BasicHttpStatus.SC_GATEWAY_TIMEOUT };
		for (BasicHttpStatus status : shipped) {
			String html = page.getErrorPage(request, response(), new HttpException(status));
			assertEquals(classpathPage("error" + status.getStatusCode() + ".html"), html, status.toString());
			assertFalse(html.contains("th:"), status.toString());
		}
	}

	@Test
	public void testBuiltInPageWhenNoBundledPage() {
		HttpResponse response = response();
		String html = new ErrorPage().getErrorPage(request, response,
			new HttpException(BasicHttpStatus.SC_TOO_MANY_REQUESTS));

		assertTrue(html.contains("<title>429 Too Many Requests</title>"), html);
		assertTrue(html.contains("<h1>429 Too Many Requests</h1>"), html);
		assertEquals(429, response.getStatusLine().getStatusCode());
	}

	@Test
	public void testBuiltInPageEscapesTheReasonPhrase() {
		String html = new ErrorPage().getErrorPage(request, response(),
			new HttpException(BasicHttpStatus.SC_IM_A_TEAPOT));

		assertTrue(html.contains("<h1>418 I&#39;m a teapot</h1>"), html);
	}

	@Test
	public void testFileInDirIsReturnedVerbatim(@TempDir Path dir) throws Exception {
		Files.writeString(dir.resolve("error404.html"), TEMPLATE_LOOKING_HTML, StandardCharsets.UTF_8);

		HttpResponse response = response();
		String html = new ErrorPage(dir(dir), null).getErrorPage(request, response,
			new HttpException(BasicHttpStatus.SC_NOT_FOUND));

		assertEquals(TEMPLATE_LOOKING_HTML, html);
		assertEquals(404, response.getStatusLine().getStatusCode());
	}

	@Test
	public void testErrorHtmlInDirWhenNoPageForTheStatus(@TempDir Path dir) throws Exception {
		Files.writeString(dir.resolve("error.html"), "<p>generic</p>", StandardCharsets.UTF_8);
		Files.writeString(dir.resolve("error404.html"), "<p>not found</p>", StandardCharsets.UTF_8);
		ErrorPage page = new ErrorPage(dir(dir), null);

		assertEquals("<p>generic</p>", page.getErrorPage(request, response(),
			new HttpException(BasicHttpStatus.SC_INTERNAL_SERVER_ERROR)));
		assertEquals("<p>not found</p>", page.getErrorPage(request, response(),
			new HttpException(BasicHttpStatus.SC_NOT_FOUND)));
	}

	@Test
	public void testDirDoesNotFallBackToBundledPages(@TempDir Path dir) throws Exception {
		String html = new ErrorPage(dir(dir), null).getErrorPage(request, response(),
			new HttpException(BasicHttpStatus.SC_NOT_FOUND));

		assertNotEquals(classpathPage("error404.html"), html);
		assertTrue(html.contains("<h1>404 Not Found</h1>"), html);
		assertFalse(html.contains("The requested URL was not found"), html);
	}

	@Test
	public void testMissingDirFallsBackToBuiltInPage(@TempDir Path dir) {
		String html = new ErrorPage(dir(dir.resolve("no-such-dir")), null).getErrorPage(request, response(),
			new HttpException(BasicHttpStatus.SC_SERVICE_UNAVAILABLE));

		assertTrue(html.contains("<h1>503 Service Unavailable</h1>"), html);
	}

	@Test
	public void testDirectoryNamedLikeThePageIsIgnored(@TempDir Path dir) throws Exception {
		Files.createDirectory(dir.resolve("error404.html"));
		Files.writeString(dir.resolve("error.html"), "<p>generic</p>", StandardCharsets.UTF_8);

		assertEquals("<p>generic</p>", new ErrorPage(dir(dir), null).getErrorPage(request, response(),
			new HttpException(BasicHttpStatus.SC_NOT_FOUND)));
	}

	@Test
	public void testBlankDirMeansClasspath() throws Exception {
		Properties props = new Properties();
		props.setProperty(ErrorPage.ERROR_PAGE_DIR, "  ");

		assertEquals(classpathPage("error404.html"), new ErrorPage(props, null).getErrorPage(request, response(),
			new HttpException(BasicHttpStatus.SC_NOT_FOUND)));
	}
}
