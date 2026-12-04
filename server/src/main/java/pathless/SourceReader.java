package pathless;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.swing.text.MutableAttributeSet;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.io.SocketConfig;
import org.apache.hc.core5.util.Timeout;
import org.springframework.stereotype.Component;

@Component
class SourceReader {
    static final int MAX_LINKS = 5;
    private static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_EXCERPT = 3500;
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);
    private final CloseableHttpClient http = HttpClients.custom()
        .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
            .setDnsResolver(new PublicDnsResolver())
            .setDefaultSocketConfig(SocketConfig.custom().setSoTimeout(Timeout.ofSeconds(4)).build()).build())
        .setDefaultRequestConfig(RequestConfig.custom().setResponseTimeout(Timeout.ofSeconds(4)).build())
        .disableAutomaticRetries().disableRedirectHandling().disableCookieManagement().disableContentCompression().build();

    record Excerpts(List<Map<String, String>> sources, List<Map<String, String>> warnings) {}
    record Page(String title, String excerpt) {}
    private record Response(String redirect, String mime, String text) {}

    Excerpts read(List<String> links) {
        var sources = new ArrayList<Map<String, String>>();
        var warnings = new ArrayList<Map<String, String>>();
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            var reads = links.stream().map(link -> executor.submit(() -> readOne(link))).toList();
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(14);
            for (int i = 0; i < reads.size(); i++) {
                try {
                    sources.add(reads.get(i).get(Math.max(0, until - System.nanoTime()), TimeUnit.NANOSECONDS));
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) {
                    warnings.add(Map.of("url", links.get(i), "message", "无法读取，请打开原网页或粘贴摘录"));
                }
            }
        } finally {
            executor.shutdownNow();
        }
        return new Excerpts(List.copyOf(sources), List.copyOf(warnings));
    }

    private Map<String, String> readOne(String original) throws IOException {
        URI target = checkedUri(original);
        for (int redirects = 0; redirects <= 3; redirects++) {
            var request = new HttpGet(target);
            request.setHeader(HttpHeaders.ACCEPT, "text/html, application/xhtml+xml, text/plain");
            request.setHeader(HttpHeaders.ACCEPT_ENCODING, "identity");
            Response response;
            try {
                response = http.execute(request, reply -> {
                    if (REDIRECTS.contains(reply.getCode())) {
                        Header location = reply.getFirstHeader(HttpHeaders.LOCATION);
                        request.cancel();
                        if (location == null || location.getValue().isBlank()) throw new IOException("Missing redirect target");
                        return new Response(location.getValue(), "", "");
                    }
                    if (reply.getCode() != 200 || reply.getEntity() == null) {
                        request.cancel();
                        throw new IOException("Source unavailable");
                    }
                    var entity = reply.getEntity();
                    if (entity.getContentLength() > MAX_BYTES) {
                        request.cancel();
                        throw new IOException("Source exceeds size limit");
                    }
                    var type = entity.getContentType() == null ? null : ContentType.parse(entity.getContentType());
                    String mime = type == null ? "" : type.getMimeType();
                    if (!Set.of("text/html", "application/xhtml+xml", "text/plain").contains(mime)) {
                        request.cancel();
                        throw new IOException("Unsupported source format");
                    }
                    if (entity.getContentEncoding() != null && !entity.getContentEncoding().equalsIgnoreCase("identity")) {
                        request.cancel();
                        throw new IOException("Unsupported source encoding");
                    }
                    try (var bytes = entity.getContent()) {
                        byte[] body = bytes.readNBytes(MAX_BYTES + 1);
                        if (body.length > MAX_BYTES) {
                            request.cancel();
                            throw new IOException("Source exceeds size limit");
                        }
                        var charset = type.getCharset();
                        return new Response(null, mime, new String(body, charset == null ? StandardCharsets.UTF_8 : charset));
                    }
                });
            } finally {
                request.cancel();
            }
            if (response.redirect() != null) {
                target = checkedUri(target.resolve(response.redirect()).toString());
                continue;
            }
            var page = response.mime().equals("text/plain") ? plainText(response.text()) : parse(response.text());
            if (page.excerpt().length() < 20) throw new IOException("No readable source text");
            return Map.of("title", page.title().isBlank() ? target.getHost() : page.title(), "url", original,
                "resolvedUrl", target.toString(), "retrievedAt", Instant.now().toString(), "excerpt", page.excerpt());
        }
        throw new IOException("Too many source redirects");
    }

    private static Page plainText(String text) {
        String title = text.lines().limit(30).map(String::strip).filter(line -> line.startsWith("# "))
            .findFirst().map(line -> compact(line.substring(2), 240)).orElse("");
        return new Page(title, compact(text, MAX_EXCERPT));
    }

    static URI checkedUri(String raw) throws IOException {
        try {
            var uri = URI.create(raw.split("#", 2)[0]);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost();
            if (!Set.of("http", "https").contains(scheme) || uri.getRawUserInfo() != null || host == null ||
                !host.toLowerCase(Locale.ROOT).matches("(?:[a-z0-9-]+\\.)+[a-z][a-z0-9-]*\\.?") ||
                (uri.getPort() != -1 && uri.getPort() != (scheme.equals("https") ? 443 : 80))) {
                throw new IOException("Only public web page addresses are supported");
            }
            return uri;
        } catch (IllegalArgumentException failure) {
            throw new IOException("Invalid source address", failure);
        }
    }

    static boolean publicAddress(InetAddress address) {
        byte[] bytes = address.getAddress();
        int first = Byte.toUnsignedInt(bytes[0]);
        int second = Byte.toUnsignedInt(bytes[1]);
        if (bytes.length == 16) {
            // Admit global unicast only. Exclude transition and special-purpose ranges.
            int third = Byte.toUnsignedInt(bytes[2]);
            return (first & 0xe0) == 0x20 && !(first == 0x20 && (second == 2 ||
                (second == 1 && (third < 2 || (third == 0x0d && Byte.toUnsignedInt(bytes[3]) == 0xb8)))));
        }
        int third = Byte.toUnsignedInt(bytes[2]);
        return first > 0 && first < 224 && first != 10 && first != 127 &&
            !(first == 100 && second >= 64 && second <= 127) && !(first == 169 && second == 254) &&
            !(first == 172 && second >= 16 && second <= 31) &&
            !(first == 192 && (second == 168 || (second == 0 && (third == 0 || third == 2)) || (second == 88 && third == 99))) &&
            !(first == 198 && (second == 18 || second == 19 || (second == 51 && third == 100))) &&
            !(first == 203 && second == 0 && third == 113);
    }

    private static class PublicDnsResolver extends SystemDefaultDnsResolver {
        @Override
        public InetAddress[] resolve(String host) throws UnknownHostException {
            var resolved = super.resolve(host);
            for (var address : resolved) {
                if (!publicAddress(address)) throw new UnknownHostException("Source resolves outside public internet");
            }
            return resolved;
        }
    }

    static Page parse(String html) throws IOException {
        var body = new StringBuilder();
        var main = new StringBuilder();
        var title = new StringBuilder();
        new ParserDelegator().parse(new StringReader(html), new HTMLEditorKit.ParserCallback() {
            private boolean heading;
            private boolean inBody;
            private int ignored;
            private int mainDepth;

            @Override public void handleStartTag(HTML.Tag tag, MutableAttributeSet attributes, int offset) {
                if (tag == HTML.Tag.TITLE) heading = true;
                if (tag == HTML.Tag.BODY) inBody = true;
                if (tag == HTML.Tag.SCRIPT || tag == HTML.Tag.STYLE) ignored++;
            }

            @Override public void handleEndTag(HTML.Tag tag, int offset) {
                if (tag == HTML.Tag.TITLE) heading = false;
                if (tag == HTML.Tag.BODY) inBody = false;
                if (tag == HTML.Tag.SCRIPT || tag == HTML.Tag.STYLE) ignored = Math.max(0, ignored - 1);
            }

            @Override public void handleText(char[] text, int offset) {
                if (ignored != 0) return;
                if (heading) title.append(text).append(' ');
                else if (inBody && body.length() < MAX_BYTES) {
                    body.append(text).append(' ');
                    if (mainDepth > 0) main.append(text).append(' ');
                }
            }

            @Override public void handleSimpleTag(HTML.Tag tag, MutableAttributeSet attributes, int offset) {
                boolean end = attributes.isDefined(HTML.Attribute.ENDTAG);
                if (Set.of("main", "article").contains(tag.toString())) mainDepth = end ? Math.max(0, mainDepth - 1) : mainDepth + 1;
                if (Set.of("nav", "footer", "aside").contains(tag.toString())) ignored = end ? Math.max(0, ignored - 1) : ignored + 1;
            }
        }, true);
        var primary = compact(main.toString(), MAX_EXCERPT);
        return new Page(compact(title.toString(), 240), primary.length() >= 20 ? primary : compact(body.toString(), MAX_EXCERPT));
    }

    private static String compact(String text, int limit) {
        String cleaned = text.replaceAll("[\\p{Cntrl}\\p{Z}\\s]+", " ").strip();
        int end = cleaned.offsetByCodePoints(0, Math.min(limit, cleaned.codePointCount(0, cleaned.length())));
        return cleaned.substring(0, end);
    }

    @PreDestroy void close() throws IOException {
        http.close();
    }
}
