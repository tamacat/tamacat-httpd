# tamacat-httpd 1.7 Migration Guide (from 1.6)

`1.7.0-tc11.0.27` is the successor of `1.6.0-tc9.0.122`. It embeds
**Tomcat 11.0.27** instead of Tomcat 9.0.122 and is built for **Java 25**
instead of Java 8. Like 1.6, it keeps the vendored HttpCore 4.4 layer
(`org.tamacat.httpcore4`); it does not move to HttpComponents Core 5 (that is
the `v2.0` line).

This guide lists every change that can affect an existing 1.6 deployment
(items B-1 to B-16), what changes, and what you need to do. A table of every
dependency change follows at the end.

Behaviour described as **measured** was observed by running the packaged
`jar-with-dependencies` (Java 25.0.1) or the Docker image built from
`docker/tamacat`. Statements that come only from reading the code say so where
they appear.

## Summary

| # | Change | Who is affected |
|---|---|---|
| B-1 | Java 25 is required | Everyone |
| B-2 | Tomcat 9 -> Tomcat 11; webapps move to `jakarta.*` | Users of the Tomcat integration |
| B-3 | `allowRemoteAddrValve` values are netmasks, not regular expressions | Users of the Tomcat access filter |
| B-4 | An unusable `allowRemoteAddrValve` value stops startup | Users of the Tomcat access filter |
| B-5 | `StringUtils.formatJson(String)` is removed | Code calling that method |
| B-6 | The logging back end is tamacat-logging; `logback.xml` is no longer read | Users of `logback.xml`, or of another SLF4J binding |
| B-7 | `commons-codec`, `commons-logging` and JAXB are no longer pulled in | Code that got those libraries through tamacat-httpd |
| B-8 | The mTLS certificate array has the type `java.security.cert.X509Certificate[]` | Code reading the client certificate attribute |
| B-9 | `jar-with-dependencies` is built with the shade plugin | Tooling that depends on the jar's internal layout |
| B-10 | `allowRemoteAddrValue(Context)` is renamed to `applyRemoteAddrFilter(Context)` | Subclasses of `TomcatHandler` / `TomcatServerHandler` |
| B-11 | The Jasper work directory must be deleted before the first start | Users of JSPs who keep the work directory across upgrades |
| B-12 | The Docker image is a distroless multi-stage build | Users of the bundled Docker files |
| B-13 | Requests whose URL cannot be built are answered with 404 | Clients that send unencoded special characters through the reverse proxy |
| B-14 | Configured URLs must follow `java.net.URI` syntax | Configurations with unencoded special characters in URLs |
| B-15 | Request paths are normalized (`//`, `.`, `..`) before the service is chosen; paths that cannot be normalized are answered with 400 | Clients that send `.`, `..` or `//` in the request path |
| B-16 | Thymeleaf, Velocity and directory listings are removed; error pages are fixed HTML files | Users of `ThymeleafHttpHandler`, `VelocityHttpHandler`, `VelocityActionFilter`, `listings`, or customized error page templates |

**Read B-4 and B-11 first.** B-4 can stop a server that started under 1.6;
B-11 makes every JSP fail although nothing in your configuration is wrong.

---

## B-1. Java 25 is required

The classes are compiled for Java 25 (class-file major version 69). A JVM
older than 25 rejects them with `UnsupportedClassVersionError`.

**What to do:** run tamacat-httpd on a Java 25 runtime.

Java 25 is this project's choice, not a requirement of Tomcat 11: Tomcat 11.0.27
itself needs Java 17 (`org/apache/catalina/startup/Tomcat.class` is major
version 61). If you rebuild with a lower level, note that `pom.xml` declares it
in two places that must agree: the `maven.compiler.source` /
`maven.compiler.target` properties and the explicit `<source>` / `<target>` of
`maven-compiler-plugin`, which take precedence over the properties.

## B-2. Tomcat 11; webapps move to `jakarta.*`

The embedded Tomcat moves from 9.0.122 to 11.0.27 (Servlet 6.1, Jakarta EE 11).
Tomcat 11 implements the `jakarta.servlet` API; it does not load webapps that
are compiled against `javax.servlet`.

**What to do:**

- Migrate the webapps you deploy through `TomcatHandler` or
  `TomcatServerHandler` from `javax.servlet.*` to `jakarta.servlet.*` (and the
  other `javax.*` Jakarta EE packages to `jakarta.*`).
- Tomcat is still an **optional** dependency. If you use the Tomcat
  integration, declare `org.apache.tomcat.embed:tomcat-embed-core` and
  `tomcat-embed-jasper` at version 11.0.27 yourself, as you did for 9.0.122.

The Tomcat API that tamacat-httpd itself calls has the same signatures in
9.0.122 and 11.0.27, so the XML DI configuration of the handlers is unchanged.

## B-3. `allowRemoteAddrValve` values are netmasks

The property name is unchanged (`<property name="allowRemoteAddrValve">`,
`setAllowRemoteAddrValve(String)`). Only the value is read differently:
1.6 passed it to Tomcat's `RemoteAddrValve`, which reads a **regular
expression**; 1.7 passes it to `RemoteCIDRValve`, which reads a **comma
separated list of netmasks**.

**What to do:** rewrite regular-expression values as netmasks.

| 1.6 value (regular expression) | 1.7 value (netmask list) | Note |
|---|---|---|
| `127.0.0.1` | `127.0.0.1` | Unchanged. A single address without `/` is accepted as is. |
| `192\.168\..*` | `192.168.0.0/16` | A prefix match becomes a CIDR block. |
| `10\.0\.0\.1\|10\.0\.0\.2` | `10.0.0.1,10.0.0.2` | Alternation becomes a comma separated list. |

The value in both bundled configurations
(`docker/tamacat/conf/tomcat/components.xml` and
`src/test/resources/tomcat/components.xml`) is `127.0.0.1` and needs no change.
An unset or empty value still means "no filter" (no valve is registered).

## B-4. An unusable `allowRemoteAddrValve` value stops startup

In 1.6 the filter was applied inside the `try` block that deploys the webapp.
An unusable value was caught, logged as a WARN, and the server started **with
the webapp deployed and no access filter on it**.

In 1.7 the filter is applied outside that block. An unusable value raises
`IllegalArgumentException`, which propagates out of `setServiceUrl` and stops
the `HttpEngine`'s initialisation before its listening socket is opened. Because
B-3 reads the value as a netmask list, a regular-expression value that is not
also a valid netmask list (for example `192\.168\..*`) is unusable, and a
configuration that started under 1.6 can refuse to start under 1.7. Values that
are valid in both syntaxes, such as `127.0.0.1` (see the table in B-3), keep
working. That refusal reports a protection gap that already existed; fix the
value (B-3) rather than reverting.

Failures that are not about the filter are unchanged: a missing webapps
directory or a failing `addWebapp` still logs a WARN and the server starts. With
war auto-deployment (`useWarDeploy=true`), all wars are deployed first and the
filter is then applied to every deployed context; a filter failure still stops
startup.

What is guaranteed, and what is not:

| Configuration | `TomcatHandler` (Tomcat binds `127.0.0.1` by default; tamacat-httpd proxies to it) | `TomcatServerHandler` (Tomcat binds `0.0.0.0` by default; its connector faces clients) |
|---|---|---|
| One `HttpEngine` in the JVM | The listening socket is not opened and Tomcat is not started. | The same. Tomcat's connector is not opened. |
| Several `HttpEngine`s in the JVM (`Httpd.main` accepts several comma separated configuration files and starts one engine per file) | **Not guaranteed.** The failed engine's Tomcat instance is already registered in the JVM-wide `TomcatManager.MANAGER`, with its webapps added and no filter. When another engine starts successfully, `TomcatManager.start()` starts every registered instance, including that one. Exposure is limited to loopback. | **Not guaranteed**, by the same mechanism, and Tomcat listens on all interfaces. |

**Measured** with the packaged jar and the value `192\.168\..*`:

- One engine, for both `TomcatHandler` and `TomcatServerHandler`: neither the
  tamacat-httpd port nor the Tomcat port was listening, and a direct request to
  the Tomcat port was refused. The `IllegalArgumentException` ("Invalid
  configuration provided for [allow]") is printed as an uncaught exception of
  the engine's thread. Because no other non-daemon thread is left, **the JVM
  then exits, with exit status 0**. A supervisor that restarts or alerts only on
  a non-zero exit status does not see this as a failure; check the log.
- Several engines (two configuration files): the process keeps running for the
  engine that started. When that engine also deployed a Tomcat webapp, the
  failed engine's webapp was served on its own Tomcat port without the filter in
  every run (`TomcatHandler`: 3 of 3 runs, on loopback; `TomcatServerHandler`:
  1 of 1 run, also on the machine's LAN address, where a working filter of
  `127.0.0.1` answers 403). When the other engine had no Tomcat webapp of its
  own, the failed engine's Tomcat was not started in 3 of 3 runs, only because
  that engine called `TomcatManager.start()` before the failed engine had
  registered its instance. The outcome depends on thread timing; do not rely
  on it.

**What to do:** fix the value. If you run several engines in one JVM together
with a Tomcat handler, check the startup log for the
`IllegalArgumentException` instead of relying on the server not starting.

## B-5. `StringUtils.formatJson(String)` is removed

`org.tamacat.httpd.core.util.StringUtils.formatJson(String)` relied on the
`javax.script` JavaScript engine, which no longer ships with the JDK. The
method and its `javax.script` imports are removed.

**What to do:** if your code calls it, use a JSON library of your choice to
pretty-print. 1.7 ships none.

## B-6. The logging back end is tamacat-logging; `logback.xml` is no longer read

1.6 declared `slf4j-api` as a required dependency and `logback-classic` and
`logback-core` 1.3.16 as optional ones. 1.7 declares
`org.tamacat:tamacat-logging` 1.1.0 as a required dependency: one jar with no
dependencies of its own that registers itself as the SLF4J 2.x provider (it
uses the `slf4j-api` that tamacat-httpd declares) and as the
`java.lang.System.Logger` back end, and which writes to standard output only.
Logback, `logstash-logback-encoder` and Jackson are not dependencies of 1.7.
tamacat-logging is not on Maven Central; it is published to the tamacat.org
Maven repository, which the `pom.xml` of tamacat-httpd declares. See
<https://github.com/tamacat/tamacat-logging> for its documentation.

The code of tamacat-httpd is unchanged by this: it logs through the SLF4J API
(`org.slf4j.Logger`, `MDC`) as before.

**What to do:**

- **Move your logging configuration.** `logback.xml` is not read any more.
  tamacat-logging reads `tamacat-logging.properties` from the class path (the
  Docker image has `/app/conf` on the class path), or the file named by
  `-Dtamacat.logging.config=<file>`. `docker/tamacat/conf/tamacat-logging.properties`
  is the file the image ships; it has the same levels as the former
  `logback.xml`. The usual translations:

  | logback | tamacat-logging |
  |---|---|
  | `<logger name="org.tamacat" level="INFO"/>` | `level.org.tamacat=INFO` |
  | `<root level="WARN">` | `level.root=WARN` |
  | `<pattern>%date [%thread] [%-5level] %logger{40} %message%n</pattern>` | `pattern=%d [%thread] [%level] %logger{40} - %msg%labels%n%ex` |
  | `%X{ip}` | `%labels{ip}`, or `%labels` for every MDC entry |
  | an encoder that writes JSON | `format=json`, or the environment variable `TAMACAT_LOG_FORMAT=json` (ECS JSON Lines) |
  | JSON key names other than the ECS ones (for example `level` instead of `log.level`) | `json.key.<ECS field>=<name>`, for example `json.key.log.level=level` (since tamacat-logging 1.1.0) |

  The pattern language is deliberately small (`%d %level %thread %logger{n}
  %msg %labels %labels{key} %ex %ex{oneline} %n %%`), an unknown token is a
  configuration error, and there are no appenders, lookups, `${...}`
  expansion or XML configuration. All settings are described in the
  tamacat-logging README.
- **The access log now shows the client.** The access log sets the MDC entries
  `ip` and `user`. The pattern of the shipped Docker `logback.xml` did not print
  them; the new one prints them through `%labels`
  (`{ip="203.0.113.7", user="-"}`; under `labels` in JSON). Measured with the
  `jar-with-dependencies`: an access log line ends with
  `{ip="0:0:0:0:0:0:0:1", user="-"}`. Remove `%labels` from the pattern to
  get the old lines back.
- **Logged values are escaped.** tamacat-logging escapes line breaks and
  other control characters in everything it writes, such as the request URI
  of an access log line, so a request cannot forge a log line.
- **Another SLF4J binding.** If you use `slf4j-simple`, `log4j-slf4j2-impl` or
  logback, exclude `org.tamacat:tamacat-logging` from the tamacat-httpd
  dependency, or SLF4J will see two providers.
- **Logback with the embedded Tomcat.** `logback-classic` registers a
  `ServletContainerInitializer` (for `jakarta.servlet` in 1.6.x) whose
  listener stops the JVM-wide logback `LoggerContext` when any webapp stops, and
  all logging of the process would stop from then on. 1.7 used to set the
  system property `logbackDisableServletContainerInitializer` to `true` for
  that reason; since tamacat-logging has no such initializer, `TomcatManager` no
  longer sets it. If you bring logback yourself, start the JVM with
  `-DlogbackDisableServletContainerInitializer=true`. A unit test starts and
  stops a webapp and checks that application logging continues.
- **Licenses.** tamacat-logging is Apache License 2.0, SLF4J is MIT as before.
  Logback (EPL 2.0 or LGPL 2.1) is no longer shipped.

## B-7. `commons-codec`, `commons-logging` and JAXB are no longer pulled in

1.6 had these compile-scope dependencies, which reached your classpath
transitively:

- `commons-codec:commons-codec` 1.22.1
- `commons-logging:commons-logging` 1.4.0 (tamacat-httpd's own tests no
  longer use it either)
- `jakarta.xml.bind:jakarta.xml.bind-api` 2.3.3 with
  `jakarta.activation:jakarta.activation-api` 1.2.2
- `com.sun.xml.bind:jaxb-impl` 2.3.9 with `com.sun.activation:jakarta.activation`
  1.2.2 (runtime)

tamacat-httpd no longer uses them: hexadecimal formatting uses
`java.util.HexFormat`, and the `javax.xml.bind` dependency is gone.

**What to do:** if your code uses any of these libraries, declare them in your
own build. The full list of dependency changes is in
[Dependency changes](#dependency-changes).

## B-8. The mTLS certificate array is `java.security.cert.X509Certificate[]`

With TLS client authentication, `RequestUtils` stores the peer certificate chain
in the `HttpContext`. 1.6 stored the result of the deprecated
`SSLSession.getPeerCertificateChain()`, a `javax.security.cert.X509Certificate[]`.
1.7 stores the X.509 entries of `SSLSession.getPeerCertificates()`, in their
original order, as a `java.security.cert.X509Certificate[]`.

The attribute keys are unchanged, including the historical key
`"javax.security.cert.X509Certificate[]"`; only the value's type changes. The
principal (`SSLSession.getPeerPrincipal`), the session id and the cipher suite
attributes are unchanged.

**What to do:** where your code casts the value of
`"javax.security.cert.X509Certificate[]"`, cast it to
`java.security.cert.X509Certificate[]` instead.

## B-9. `jar-with-dependencies` is built with the shade plugin

1.6 built `jar-with-dependencies` with `maven-assembly-plugin`; 1.7 builds it
with `maven-shade-plugin` 3.6.0. The file name keeps the same form:
`tamacat-httpd-1.7.0-tc11.0.27-jar-with-dependencies.jar`. Service files under
`META-INF/services` are merged, and the manifest now contains
`Multi-Release: true`.

The jar contains `META-INF/versions/9/module-info.class` of the shaded
`commons-lang3`. On the module path, the whole jar would therefore be read as
the module `org.apache.commons.lang3`.

**What to do:** keep using the jar on the class path (as the bundled Docker
image does). If a tool inspects the jar's internal layout, re-check it against
the new jar.

## B-10. `allowRemoteAddrValue(Context)` is renamed

The `protected` method on `TomcatHandler` and `TomcatServerHandler` is renamed:

```java
// 1.6
protected void allowRemoteAddrValue(Context ctx)

// 1.7
protected void applyRemoteAddrFilter(Context ctx)
```

The old name is not kept. The XML property `allowRemoteAddrValve` and its
setter are unchanged (B-3).

**What to do:** if you subclass either handler and override or call the method,
rename it.

## B-11. Delete the Jasper work directory before the first start

Jasper caches the servlets it generates from JSPs under the handler's work
directory (`TomcatHandler`'s `work` property, default `${server.home}`) and
decides whether a cached servlet is stale only by timestamps. A work directory
populated by Tomcat 9 holds classes compiled against `javax.servlet`; Tomcat 11
loads them as they are and every JSP request fails, for example with
`java.lang.NoClassDefFoundError: javax/servlet/ServletResponse`.

**What to do:** before the first start of 1.7, delete the work directory (the
path that the handler's `work` property resolves to). It is regenerated on the
next request. Do the same in any deployment that reuses a work volume between
releases.

**Measured** with 1.7: a work directory populated by 1.6.0-tc9.0.122 (Java 8)
serving `request.jsp` made 1.7 answer that JSP with 500 and log
`java.lang.NoClassDefFoundError: javax/servlet/ServletResponse`; a JSP that 1.6
had not compiled was served normally. After the work directory was deleted, 1.7
served `request.jsp` with 200.

## B-12. The Docker image is a distroless multi-stage build

`docker/tamacat/Dockerfile` and `docker/docker-compose.yml` change as follows
compared with 1.6:

| Aspect | 1.6 | 1.7 |
|---|---|---|
| Base image | `adoptopenjdk/openjdk8:alpine-jre` (Java 8 JRE, cannot run B-1's class files) | Two stages, both pinned by digest: an `amazoncorretto:25` builder that creates a reduced JRE with `jlink`, and a final `gcr.io/distroless/base-nossl-debian12` image |
| Shell and packages | `apk` installs `bash` and `curl` | No shell, no package manager, no `curl` in the final image |
| JRE | the base image's `java` | `/opt/jre` (jlink modules: `java.base`, `java.desktop`, `java.instrument`, `java.management`, `java.management.rmi`, `java.naming`, `java.rmi`, `java.security.jgss`, `java.sql`, `jdk.crypto.ec`) |
| Layout in the image | `/usr/local/tamacat-httpd/lib/<jar>`, `/usr/local/tamacat-httpd/{conf,htdocs,webapps}` | `/app/app.jar`, `/app/{conf,htdocs,webapps}` |
| File ownership | not set | `conf`, `htdocs`, `webapps` are copied with `--chown=65532:65532` |
| `CLASSPATH` | `.../conf:.../lib/tamacat-httpd-1.6.0-tc9.0.122-jar-with-dependencies.jar` | `/app/conf:/app/app.jar` |
| `ENTRYPOINT` | `["java", "org.tamacat.httpd.Httpd", "httpd.xml"]` | `["/opt/jre/bin/java", "org.tamacat.httpd.Httpd", "httpd.xml"]` |
| Health check | compose only: `curl -f http://localhost/check.html` | Dockerfile `HEALTHCHECK` and compose `healthcheck` both run `java -cp /app/app.jar org.tamacat.httpd.HealthCheck` (new class; GET `http://localhost/check.html`, exit 0 on 200) |
| compose `container_name` | `tamacat-httpd-1.6` | `tamacat-httpd-1.7` |
| compose `build.context` | `tamacat-httpd` (a directory that does not exist under `docker/`) | `tamacat` (`docker/tamacat`) |
| compose `cap_add` | none | `NET_BIND_SERVICE` |
| Exposed port, command | `EXPOSE 80`, `httpd.xml` | unchanged |

The jar is still built with `mvn package` outside Docker. Copy
`target/tamacat-httpd-1.7.0-tc11.0.27-jar-with-dependencies.jar` to
`docker/tamacat/target/` before `docker compose build`. `docker/tamacat/conf`
is unchanged.

**What to do:** customisations that run shell commands or install packages in
the image no longer work; build them in another stage. If you mount volumes
into `/app`, check their ownership against UID/GID 65532. Update anything that
refers to the old paths or the old container name.

**Measured** on an image built from `docker/tamacat` (Podman 5.7 through the
Docker CLI, and `docker compose up`):

- The server starts, `check.html` answers 200 and the health status becomes
  `healthy`. With a webapp mounted at `/app/webapps/examples`, a JSP with
  scriptlets is compiled and served (200), under `/examples/` and through the
  `/test/` reverse proxy of the bundled configuration. The logs contain no
  `NoClassDefFoundError` or `ClassNotFoundException`.
- The container runs as UID 65532 (`docker inspect` gives `User` `65532`,
  `docker top` shows the `java` process as 65532). The Dockerfile has no `USER`
  instruction; the value comes from the configuration of the pinned
  distroless digest.
- The exported file system has no files under `bin/`, `sbin/`, `usr/bin/` and
  `usr/sbin/`, and no `libssl` / `libcrypto`; starting the image with
  `--entrypoint /bin/sh` or `/usr/bin/openssl` fails with "not found".
- Besides the modules listed above, the runtime contains the modules they
  require: `java.datatransfer`, `java.logging`, `java.prefs`,
  `java.security.sasl`, `java.transaction.xa` and `java.xml`.

With Podman, an image built through the Docker CLI or `docker compose` is in
the OCI format, which has no `HEALTHCHECK`: the image had no health check of
its own. The compose file's `healthcheck` still applied (the compose container
became `healthy`). `podman build --format docker` keeps the Dockerfile's
`HEALTHCHECK`.

The bundled `conf/url-config.xml` (unchanged from 1.6) maps `/examples/` to
`TomcatHandler`, but the image's `webapps` directory is empty, so startup logs
a WARNING with a `NoSuchFileException` for `/app/webapps/examples`. Mount or
copy your webapps there.

Known issue, not new in 1.7 (measured identically with 1.6.0-tc9.0.122): when
the server listens on port 80 and a request's `Host` header carries a port
(for example `localhost:8080` because the container's port 80 is published as
host port 8080), the `Host` header that `TomcatHandler` sends to Tomcat becomes
the backend address followed by the original port (`127.0.0.1:8080:8080` with
the bundled configuration), and Tomcat answers **400**. Publish the container's
port 80 as host port 80 (as `docker-compose.yml` does), or put a proxy in front
that sends `Host` without a port.

## B-13. Requests whose URL cannot be built are answered with 404

1.7 builds URLs with `java.net.URI` instead of the deprecated `java.net.URL`
constructors. `URI` enforces the RFC 2396 syntax, so the reverse proxy (and
`RedirectHttpHandler`) can no longer build a backend URL for a request whose
request URI, **path or query string**, does not follow that syntax. Such a
request is not forwarded and is answered with **404 Not Found**. In 1.6 most of
these requests were forwarded as they were.

Examples:

| Request URI | 1.6 | 1.7 |
|---|---|---|
| Space, `\|`, `"`, `^`, `` ` ``, `\`, `<`, `>`, `[`, `]` in the path (`/x y`, `/x\|y`, `/x[1]`) | forwarded | **404** |
| `\|`, `{`, `}` in the query (`/x?a=1\|2`, `/x?a={b}`) | forwarded | **404** |
| Invalid percent escape (`/x%zz`, `/x?q=%zz`) | forwarded | **404** |
| Unencoded non-ASCII (`/x/é`, `/x?q=日本`) | forwarded | forwarded |
| `[`, `]` in the query (`/x?a[]=1`), fragment (`/x#f`) | forwarded | forwarded |

The table shows tested examples, not a complete list of rejected characters.

Also answered with 404:

- A `Host` header whose value is not a valid URL host (for example `a b` or
  `h{1}`) when the reverse proxy rewrites the `Host` header.
- A request URI that does not start with `/` (for example `*`, `test.html`,
  `?q=1`, or `http://host` without a path) when the reverse proxy rewrites the
  `Host` header. The public static methods `RequestUtils.getRequestURL(...)`
  and `RequestUtils.getRequestHostURL(...)` now return `null` for such request
  URIs (1.6 returned a URL built from the `Host` header and the request URI).
  Building the URL through `URI` from such a request URI would let it become
  part of the authority (for example `@evil.example/x` would change the host
  to `evil.example`), so it is rejected. If you call these methods yourself,
  handle `null`; both methods could already return `null` in 1.6.
- When `RedirectHttpHandler` cannot build the target URL. (In 1.6 this case
  raised a `NullPointerException`, which the handler turned into a 503-class
  error response, by reading of the code.)

**What to do:** make sure clients percent-encode the characters above (for
example `?filter=a%7Cb` instead of `?filter=a|b`).

## B-14. Configured URLs must follow `java.net.URI` syntax

The same `URI` syntax now applies to URLs in the configuration. A value that 1.6
accepted but that contains a space, `|`, `{`, `}`, an invalid percent escape or
another character `URI` rejects is no longer accepted. The consequence depends
on where the value is configured:

| Where | Consequence in 1.7 |
|---|---|
| `url-config.xml`, `<reverse>` element | Loading the configuration fails with a `NullPointerException`. (1.6 failed the same way for values it already rejected, such as a URL without a scheme.) |
| `url-config.xml`, `host` attribute of `<service>` | No error. The service's host is silently left unset, exactly as if the attribute were absent. |
| `server.properties`, `https.CRL` with an `http://` or `https://` URL | `IllegalArgumentException` with the same message as before: `https.CRL [<value>] file not found.` `file:` and class-path CRL locations are not affected. |
| Service path of a service handled by `TomcatHandler` (the `path` attribute) | Startup continues, but the handler's backend URL is not set: every request to that service is answered with 503 (`reverseUrl is null.`). A WARN naming the service path and the parse error is logged at startup. |

The `https.CRL` row and the rejection of these values by the URL parsing are
covered by unit tests, as are the WARN and the unset backend URL for a Tomcat
service path. The other consequences (`<reverse>`, `host` attribute, the 503
for a Tomcat service path) come from reading the code; they have not been
executed against a running server.

Values that `URI` accepts, such as `http://localhost:8080/app/` or
`http://my_host:8080/x`, give the same result as in 1.6.

**What to do:** percent-encode such characters in configured URLs and in the
service paths of Tomcat-handled services.

## B-15. Request paths are normalized before the service is chosen

tamacat-httpd chooses the service by the request path, but a backend resolves
dot segments and merges `//` itself. A request such as `/app/../admin/x`
matched the `/app/` service and was forwarded as it was; the embedded Tomcat
resolved it to `/admin/x` and the `/admin` webapp answered, past any filter
configured for the `/admin/` service. This was **measured** on 1.7 before this
change, with two webapps on one Tomcat; 1.6 has the same code, by reading of it.

1.7 normalizes the path of the request URI when it reads the request, the way
Tomcat does: `//` is merged, and `.` and `..` segments are resolved (`%2e`
counts as a dot). Everything after that sees the normalized path: the choice
of the service, filters, handlers, the URI forwarded to the backend and the
access log. `/app/../admin/x` is a request to the `/admin/` service, with the
filters of that service. A path that cannot be normalized is answered with
**400 Bad Request** and reaches no service:

| Request URI | 1.6 | 1.7 |
|---|---|---|
| `.` and `..` segments (`/app/../admin/x`, `/app/./x`, `/app/x/..`) | handled as sent by the service of the path as sent | normalized (`/admin/x`, `/app/x`, `/app/`) |
| Encoded dots (`/app/%2e%2e/admin/x`, `/app/.%2E/admin/x`) | as sent | normalized (`/admin/x`) |
| Empty segments (`//admin/x`, `/app//x`) | as sent | merged (`/admin/x`, `/app/x`) |
| Above the root (`/../x`, `/app/../../x`, `/%2e%2e/x`) | as sent | **400** |
| `.` or `..` with path parameters (`/app/..;/admin/x`, `/app/.;x/y`, `/app/..%3Bx/admin/x`) | as sent | **400** |
| `.` or `..` next to an encoded or backslash separator (`/app/..%2Fadmin/x`, `/app/..%5Cadmin/x`, `/app/..\admin/x`) | as sent | **400** |
| A segment that is only path parameters, except the last (`/;x/admin/x`) | as sent | **400** |
| Dots inside a name (`/app/a..b`, `/app/...`); path parameters on a name or on the last segment (`/app/page.jsp;jsessionid=1`, `/app/;jsessionid=1`) | as sent | unchanged |
| `.`, `..` or `//` in the query or the fragment (`/app/x?next=/../y`) | as sent | unchanged |

Where 1.7 differs from Tomcat:

- Tomcat drops path parameters before it normalizes, so for Tomcat `..;x` is
  `..` and `/;x/admin/x` is `/admin/x`; with some settings it also decodes `%2F`
  or treats `\` as `/`. Other backends read these as ordinary names. 1.7 does not
  pick one reading: it answers them with 400.
- A trailing `.` or `..` segment leaves a trailing `/` (`/app/x/..` is `/app/`),
  as in RFC 3986; Tomcat leaves none (`/app`). With the trailing `/` the path
  stays in the `/app/` service.
- Other percent-escapes are kept as sent.

Other consequences:

- The handlers that serve files (`LocalFileHttpHandler` and the others) answer
  a path with `..` with 404. A path with `..` segments now reaches them
  normalized, so `/x/../index.html` serves `/index.html`. Their own check is
  kept, so a name with `..` in it (`/a..b.html`) is still answered with 404.
- Filters, handlers and the access log see the normalized path in
  `request.getRequestLine().getUri()`. The URI as sent is logged at DEBUG by
  `org.tamacat.httpd.core.StandardHttpRequestFactory`.
- A request answered with 400 here reaches no service, so the `AccessLogFilter`
  of a service does not log it, as with a request that matches no service. It
  is logged at DEBUG by `org.tamacat.httpd.handler.DefaultHttpService`.
- `DefaultReverseUrl.getReverseUrl(String)` returns `null` for a path that is
  not normalized, so `ReverseProxyHandler`, `TomcatHandler` and
  `RedirectHttpHandler` answer it with 404 if it reaches them without going
  through the server (for example when a handler is called directly).
- A server set up with another `HttpRequestFactory`
  (`DefaultWorkerExecutor.setHttpRequestFactory(...)`) does not normalize;
  `DefaultHttpService` answers a path that is not normalized with 400.

The normalization, the 400 and the choice of the service are covered by unit
tests that send raw requests through the connection, the request factory and
`DefaultHttpService`. They were also **measured** with the packaged jar and two
webapps on one Tomcat.

**What to do:** usually nothing. Browsers and most HTTP clients remove dot
segments before they send a request (curl does unless `--path-as-is` is
given). Filters and access rules configured for a service now apply to the
normalized path, which is the path the backend serves. A client that sends `..`
above the root, or `.` or `..` with path parameters or an encoded separator,
gets 400 and must send the resolved path instead.

---

## B-16. Thymeleaf, Velocity and directory listings are removed; error pages are fixed HTML files

1.7 has no template engine. Error pages are fixed HTML files that are returned
as they are, and the features that needed Thymeleaf or Velocity are removed.

Removed:

- The handlers and filter that rendered templates:
  `org.tamacat.httpd.handler.ThymeleafHttpHandler`,
  `org.tamacat.httpd.handler.VelocityHttpHandler`,
  `org.tamacat.httpd.filter.VelocityActionFilter` and
  `org.tamacat.httpd.filter.RequestContext`.
- The page classes in `org.tamacat.httpd.handler.page`: `ThymeleafPage`,
  `ThymeleafErrorPage`, `ThymeleafListingsPage`, `VelocityPage`,
  `VelocityErrorPage` and `VelocityListingsPage`.
- Directory listings: the `listings` and `listingsPage` properties of
  `LocalFileHttpHandler` and `LocalFileStreamingHttpHandler`, and the protected
  members behind them (`listingPage`, `listings`, `useDirectoryListings()`).
- The bundled templates `templates-thymeleaf/` and `templates/*.vm`, the
  `spring.thymeleaf.prefix`, `.suffix` and `.cache` keys of
  `application.properties`, and `velocity.properties`, which is no longer read.
- The dependencies `org.thymeleaf:thymeleaf` (with `ognl`, `javassist` and
  `unbescape`), `org.attoparser:attoparser`,
  `org.apache.velocity:velocity-engine-core` and
  `org.apache.commons:commons-lang3` (see the dependency tables below).

### Error pages

The new class `org.tamacat.httpd.handler.page.ErrorPage` answers every error
that a handler or `DefaultHttpService` produces. For the status code of the
error it returns the first of these that exists:

1. `error<status code>.html` (for example `error404.html`)
2. `error.html`
3. HTML built into the class, showing the status code and the reason phrase
   (for example `<h1>404 Not Found</h1>`)

The files are read as UTF-8 from the directory set by the new key
`error.page.dir` in `application.properties` (read from the class path, as
before; a relative path is resolved against the working directory). Without
the key they are read from `error-pages/` in the class path, where the jar
ships the pages for 400, 401, 403, 404, 405, 416, 500, 502, 503 and 504, with
the same content as in 1.6 apart from the Thymeleaf namespace on `<html>`. When the key is set, only that directory is used:
a missing page falls back to `error.html` in the same directory and then to the
built-in HTML, not to the pages in the jar. The files are read for every error,
so a changed file takes effect without a restart.

A file is returned byte for byte as UTF-8 text: nothing in it is evaluated and
nothing from the request is written into it. `th:text`, `${...}` and similar
text stays in the page as it is. 1.6 also shipped a generic `error.html` whose
title and heading came from template expressions; 1.7 ships none, and statuses
without a page of their own get the built-in HTML.

### What happens to a 1.6 configuration

**Measured** with the packaged `jar-with-dependencies` (Java 25.0.5.1):

| Left in the configuration | 1.7 |
|---|---|
| A `ThymeleafHttpHandler` or `VelocityHttpHandler` bean that no URL in `url-config.xml` uses | Starts; the bean is never created |
| A URL whose handler is one of those beans | **Does not start.** The engine thread fails with `ClassUtilsException: id=<bean id> method or param is null. [setHttpFilter:...] in null` (the message does not name the missing class) |
| `listings` or `listingsPage` on `LocalFileHttpHandler` | Starts; the property is ignored without a message (the DI container ignores unknown string properties) |

A request for a directory is answered the same way whether `listings` was set
or not: a path ending with `/` serves the welcome file (`index.html` unless
`welcomeFile` is set) or **404** if it does not exist, and a path without the
trailing `/` gets **403**. With `listings` set to `true`, 1.6 answered these
requests with the listing page.

**What to do:**

- Remove `ThymeleafHttpHandler`, `VelocityHttpHandler` and
  `VelocityActionFilter` from `components.xml`, with the URLs that use them.
  Serve static pages with `LocalFileHttpHandler`, or move dynamic pages to a
  webapp behind `TomcatHandler` or to a backend behind `ReverseProxyHandler`.
- Remove `listings` and `listingsPage`. Put an `index.html` in each directory
  that should answer.
- If you customized the error templates, turn them into static HTML files
  named `error<status code>.html` (and optionally `error.html`), put them in
  one directory, and set `error.page.dir` to it in `application.properties`.
  Replace any expression with fixed text.
- Code that called the removed classes, or that relied on Thymeleaf, Velocity
  or commons-lang3 coming with tamacat-httpd, must declare those libraries
  itself.

---

## Not breaking, but new

- `org.tamacat.httpd.HealthCheck`: a standalone probe used by the Docker
  `HEALTHCHECK` (B-12). It sends `GET http://localhost/check.html` and exits
  with 0 on status 200, 1 otherwise.
- The test suite moved to JUnit 5 (JUnit Jupiter 6.1.3); Mockito and PowerMock
  are no longer used. This affects only builds of tamacat-httpd itself.

## What did not change

- The Java SPI (public interfaces, abstract classes and enums), apart from the
  items above.
- XML DI class names and property names, including `allowRemoteAddrValve` and
  `TomcatEmbeded`, apart from the classes and properties removed by B-16.
- `server.properties` keys.
- The contents of `META-INF/services` in the project's own resources.
- The vendored HttpCore 4.4 layer (`org.tamacat.httpcore4`), apart from the
  removal of an `AccessController.doPrivileged` call in `BasicConnFactory`.

## Dependency changes

From `mvn dependency:tree` of `1.6.0-tc9.0.122` and of `1.7.0-tc11.0.27`
(all 33 and 29 entries compared; unchanged entries are listed at the end).
B-16 later removed Thymeleaf, Velocity and the libraries that came with them;
the rows it changed are marked (B-16).

### Compile scope (reaches your classpath)

| Dependency | 1.6.0-tc9.0.122 | 1.7.0-tc11.0.27 |
|---|---|---|
| `org.apache.tomcat.embed:tomcat-embed-core` | 9.0.122 (direct, optional) | 11.0.27 (direct, optional) |
| `org.apache.tomcat.embed:tomcat-embed-jasper` | 9.0.122 (direct, optional) | 11.0.27 (direct, optional) |
| `org.apache.tomcat.embed:tomcat-embed-el` | 9.0.122 (transitive, optional) | 11.0.27 (transitive, optional) |
| `org.apache.tomcat:tomcat-annotations-api` | 9.0.122 (transitive, optional) | 11.0.27 (transitive, optional) |
| `org.eclipse.jdt:ecj` | 3.26.0 (transitive via Jasper, optional) | 3.46.100 (direct, **not optional**) |
| `org.thymeleaf:thymeleaf` | 3.1.5.RELEASE (direct) | - (B-16) |
| `ognl:ognl` | 3.3.4 (transitive via Thymeleaf) | - (B-16) |
| `org.javassist:javassist` | 3.29.0-GA (transitive via OGNL) | - (B-16) |
| `org.unbescape:unbescape` | 1.1.6.RELEASE (transitive via Thymeleaf) | - (B-16) |
| `org.attoparser:attoparser` | 2.0.7.RELEASE (transitive via Thymeleaf) | - (B-16) |
| `org.apache.velocity:velocity-engine-core` | 2.4.1 (direct, optional) | - (B-16) |
| `org.apache.commons:commons-lang3` | 3.20.0 | - (B-16) |
| `ch.qos.logback:logback-classic` | 1.3.16 (direct, optional) | - |
| `ch.qos.logback:logback-core` | 1.3.16 (direct, optional) | - |
| `org.tamacat:tamacat-logging` | - | 1.1.0 (direct, **required**) |
| `commons-codec:commons-codec` | 1.22.1 (direct) | - |
| `commons-logging:commons-logging` | 1.4.0 (direct) | - |
| `jakarta.xml.bind:jakarta.xml.bind-api` | 2.3.3 (direct) | - |
| `jakarta.activation:jakarta.activation-api` | 1.2.2 (transitive) | - |
| `com.sun.xml.bind:jaxb-impl` | 2.3.9 (direct) | - |
| `com.sun.activation:jakarta.activation` | 1.2.2 (transitive, runtime scope) | - |

### Test scope (affects only builds of tamacat-httpd)

| Dependency | 1.6.0-tc9.0.122 | 1.7.0-tc11.0.27 |
|---|---|---|
| `junit:junit` | 4.13.2 (direct) | - |
| `org.hamcrest:hamcrest-core` | 1.3 | - |
| `org.powermock:powermock-module-junit4` | 2.0.9 (direct) | - |
| `org.powermock:powermock-api-mockito2` | 2.0.9 (direct) | - |
| `org.powermock:powermock-module-junit4-common`, `powermock-reflect`, `powermock-core`, `powermock-api-support` | 2.0.9 | - |
| `org.mockito:mockito-core` | 3.3.3 | - |
| `net.bytebuddy:byte-buddy`, `byte-buddy-agent` | 1.10.14 | - |
| `org.objenesis:objenesis` | 2.6 | - |
| `org.junit.jupiter:junit-jupiter` | - | 6.1.3 (direct) |
| `org.junit.jupiter:junit-jupiter-api`, `junit-jupiter-engine`, `junit-jupiter-params` | - | 6.1.3 |
| `org.junit.platform:junit-platform-commons`, `junit-platform-engine` | - | 6.1.3 |
| `org.opentest4j:opentest4j` | - | 1.3.0 |
| `org.apiguardian:apiguardian-api` | - | 1.1.2 |
| `org.jspecify:jspecify` | - | 1.0.0 |

### Unchanged

`org.slf4j:slf4j-api` 2.0.20.
