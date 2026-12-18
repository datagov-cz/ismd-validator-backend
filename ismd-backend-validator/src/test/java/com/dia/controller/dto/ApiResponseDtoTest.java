package com.dia.controller.dto;

import com.dia.enums.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseDtoTest {

    @Test
    void error_withoutOrBlankMessage_usesTheCodesMessage() {
        String fallback = ErrorCode.UNSUPPORTED_FORMAT.getDefaultMessage();

        assertThat(ApiResponseDto.error(ErrorCode.UNSUPPORTED_FORMAT).getMessage()).isEqualTo(fallback);
        assertThat(ApiResponseDto.error(ErrorCode.UNSUPPORTED_FORMAT, "   ").getMessage()).isEqualTo(fallback);
    }

    @Test
    void error_withMessage_keepsItAndTheData() {
        ApiResponseDto<String> dto = ApiResponseDto.error(ErrorCode.UNSUPPORTED_FORMAT, "vlastní", "data");

        assertThat(dto.getMessage()).isEqualTo("vlastní");
        assertThat(dto.getData()).isEqualTo("data");
        assertThat(dto.isSuccess()).isFalse();
        assertThat(dto.getErrorCode()).isEqualTo(ErrorCode.UNSUPPORTED_FORMAT);
    }
}
