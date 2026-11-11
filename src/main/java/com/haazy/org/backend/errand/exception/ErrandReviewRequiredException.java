package com.haazy.org.backend.errand.exception;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;

/** Deadline escalation must commit even when a party's settlement attempt is rejected. */
public class ErrandReviewRequiredException extends BusinessException {
    public ErrandReviewRequiredException() {super(ErrorCode.ERRAND_REVIEW_REQUIRED);}
}
