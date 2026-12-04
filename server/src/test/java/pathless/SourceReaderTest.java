package pathless;

import java.io.IOException;
import java.net.InetAddress;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceReaderTest {
    @Test
    void capturesTitleAndReadableBodyWithoutScript() throws IOException {
        var page = SourceReader.parse("""
            <!doctype html><html><head><title>Vue &amp; Reactivity</title><script>headSecret()</script></head>
            <body><nav>Unrelated navigation</nav><main><h1>Using ref()</h1><p>A ref exposes its value through <code>.value</code>.</p>
            <script>bodySecret()</script></main></body></html>
            """);
        assertEquals("Vue & Reactivity", page.title());
        assertTrue(page.excerpt().contains("Using ref()"));
        assertTrue(page.excerpt().contains(".value"));
        assertFalse(page.excerpt().contains("Secret"));
        assertFalse(page.excerpt().contains("Unrelated navigation"));
    }

    @Test
    void checksPublicHostsAndRejectsNonPublicDestinations() throws IOException {
        assertEquals("https://vuejs.org/guide/essentials/reactivity-fundamentals.html", SourceReader.checkedUri(
            "https://vuejs.org/guide/essentials/reactivity-fundamentals.html#ref").toString());
        for (String address : new String[]{"http://localhost/", "https://127.0.0.1/", "http://[::1]/",
            "file:///etc/hosts", "https://user@vuejs.org/", "https://vuejs.org:8443/"}) {
            assertThrows(IOException.class, () -> SourceReader.checkedUri(address), address);
        }
        for (String address : new String[]{"10.1.2.3", "127.0.0.1", "169.254.169.254", "192.168.1.1", "100.64.0.1",
            "198.19.1.1", "::1", "::ffff:127.0.0.1", "2002:7f00:1::1", "fc00::1", "fe80::1"}) {
            assertFalse(SourceReader.publicAddress(InetAddress.getByName(address)), address);
        }
        assertTrue(SourceReader.publicAddress(InetAddress.getByName("1.1.1.1")));
        assertTrue(SourceReader.publicAddress(InetAddress.getByName("2606:4700:4700::1111")));
    }
}
