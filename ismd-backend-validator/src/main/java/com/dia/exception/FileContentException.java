package com.dia.exception;

/** The file reads, but its content is not a vocabulary the converter understands; the message is for the user. */
public class FileContentException extends FileParsingException {
    public FileContentException(String message) {
        super(message);
    }
}
