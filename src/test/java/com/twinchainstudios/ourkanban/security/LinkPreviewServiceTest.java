package com.twinchainstudios.ourkanban.security;

import com.twinchainstudios.ourkanban.exception.ForbiddenOperationException;
import com.twinchainstudios.ourkanban.service.domain.LinkPreviewService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Plain unit tests: no Spring context and no network (internal hosts are refused before any fetch). */
class LinkPreviewServiceTest {

    private final LinkPreviewService service = new LinkPreviewService();

    @Test
    void bareDomainGetsHttps() {
        assertThat(LinkPreviewService.parseWebUrl("example.com").toString()).isEqualTo("https://example.com");
        assertThat(LinkPreviewService.parseWebUrl("  http://example.com/a?b=1 ").toString())
                .isEqualTo("http://example.com/a?b=1");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",
            "JavaScript:alert(document.cookie)",
            "data:text/html,<script>alert(1)</script>",
            "file:///etc/passwd",
            "ftp://example.com/x",
            ""
    })
    void nonWebSchemesAreRejected(String url) {
        assertThatThrownBy(() -> LinkPreviewService.parseWebUrl(url))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://127.0.0.1:8080/",
            "http://localhost/",
            "http://10.0.0.5/",
            "http://192.168.1.1/",
            "http://172.17.0.1/",
            "http://169.254.169.254/latest/meta-data/",
            "http://[::1]/",
            "http://[fd00::1]/",
            "http://100.64.0.1/",
            "http://0.0.0.0/"
    })
    void internalAddressesAreNeverFetched(String url) {
        assertThatThrownBy(() -> service.fetchPreview(url))
                .isInstanceOf(ForbiddenOperationException.class)
                .hasMessageContaining("can't be previewed");
    }
}
