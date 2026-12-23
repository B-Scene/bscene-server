package com.umc.bscene.domain.report.exception;

import com.umc.bscene.global.exception.BaseException;
import com.umc.bscene.global.response.code.BaseResponseCode;

public class ReportException extends BaseException {

    public ReportException(BaseResponseCode baseResponseCode) {
        super(baseResponseCode);
    }
}
