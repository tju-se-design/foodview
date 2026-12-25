package com.foodview.common.api;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ErrorCodeTest {

    @Test
    void businessCodesAreGloballyUniqueAndUseValidHttpStatus() {
        Set<Integer> seenCodes = new HashSet<>();
        for (ErrorCode errorCode : ErrorCode.values()) {
            assertTrue(seenCodes.add(errorCode.code()),
                    "Duplicate business error code detected: " + errorCode.name() + "(" + errorCode.code() + ")");
            assertNotNull(errorCode.httpStatus(), "httpStatus must not be null for " + errorCode.name());
            int statusValue = errorCode.httpStatus().value();
            assertTrue(statusValue >= 400 && statusValue <= 599,
                    "Unexpected HTTP status " + statusValue + " for " + errorCode.name());
        }
    }

    @Test
    void domainBusinessCodeSeparatesHttpStatusFromCode() {
        assertEquals(1005, ErrorCode.USERNAME_ALREADY_EXISTS.code());
        assertEquals(409, ErrorCode.USERNAME_ALREADY_EXISTS.httpStatus().value());
        assertEquals(1006, ErrorCode.DATA_SCOPE_FORBIDDEN.code());
        assertEquals(403, ErrorCode.DATA_SCOPE_FORBIDDEN.httpStatus().value());
    }
}
