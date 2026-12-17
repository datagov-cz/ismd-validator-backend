package com.dia.controller.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class UrlMultipartFileTest {

    @Test
    void describesItsContent() throws Exception {
        byte[] content = {1, 2, 3};
        UrlMultipartFile file = new UrlMultipartFile(content, "a.ttl", "text/turtle");

        assertThat(file.getName()).isEqualTo("file");
        assertThat(file.getOriginalFilename()).isEqualTo("a.ttl");
        assertThat(file.getContentType()).isEqualTo("text/turtle");
        assertThat(file.isEmpty()).isFalse();
        assertThat(file.getSize()).isEqualTo(3);
        assertThat(file.getInputStream().readAllBytes()).containsExactly(1, 2, 3);
    }

    @Test
    void getBytes_returnsACopy() throws Exception {
        byte[] content = {1, 2, 3};
        UrlMultipartFile file = new UrlMultipartFile(content, "a.ttl", "text/turtle");

        file.getBytes()[0] = 9;

        assertThat(file.getBytes()).containsExactly(1, 2, 3);
    }

    @Test
    void emptyContent_isEmpty() {
        assertThat(new UrlMultipartFile(new byte[0], "a.ttl", null).isEmpty()).isTrue();
    }

    @Test
    void transferTo_writesTheContent(@TempDir Path dir) throws Exception {
        Path target = dir.resolve("out.ttl");
        new UrlMultipartFile(new byte[]{4, 5}, "a.ttl", "text/turtle").transferTo(target.toFile());

        assertThat(Files.readAllBytes(target)).containsExactly(4, 5);
    }
}
