package com.seii.legal.function.support;

/**
 * 导入文件格式错误，消息可直接展示给用户。
 */
public class ImportFormatException extends RuntimeException {

    public ImportFormatException(String message) {
        super(message);
    }

    public ImportFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
