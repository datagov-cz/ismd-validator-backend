package com.dia.controller;

import com.dia.service.ConverterService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UploadConversionController.class)
@TestPropertySource(properties = "conversion.upload.enabled=false")
class UploadConversionDisabledTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ConverterService converterService;

    @Test
    void switchedOff_answers503_withoutConverting() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "x.xlsx", null, new byte[]{1});

        mockMvc.perform(multipart("/api/converter/upload-conversion").file(file))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("UPLOAD_CONVERSION_DISABLED"));
        verifyNoInteractions(converterService);
    }
}
