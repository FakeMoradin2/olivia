package com.chong.expedientes.exception;

public class PdfAnalysisException extends RuntimeException
{
    public PdfAnalysisException (String message)
    {
        super(message);
    }

    public PdfAnalysisException(String message, Throwable cause)
    {
        super(message, cause);
    }
}
