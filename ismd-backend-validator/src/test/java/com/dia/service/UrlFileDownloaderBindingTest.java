package com.dia.service;

import com.dia.exception.UrlDownloadException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The comma-separated property, as Spring Boot binds it, becomes the trimmed list with blanks dropped. */
@SpringBootTest(classes = UrlFileDownloader.class,
        properties = "conversion.url.allowed-sources= Data.gov.cz , xn--slovnk-7va.gov.cz/sparql ,")
class UrlFileDownloaderBindingTest {

    @Autowired
    private UrlFileDownloader downloader;

    @Test
    void propertyBoundAsList() {
        UrlDownloadException e = assertThrows(UrlDownloadException.class,
                () -> downloader.download("https://example.org/a.ttl"));

        assertEquals("Z této adresy nelze soubor stáhnout. Povolené adresy: data.gov.cz, slovník.gov.cz/sparql.",
                e.getMessage());
    }
}
