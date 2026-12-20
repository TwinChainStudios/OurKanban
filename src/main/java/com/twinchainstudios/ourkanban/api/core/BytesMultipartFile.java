package com.twinchainstudios.ourkanban.api.core;

import org.springframework.lang.NonNull;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;

/** Hands bytes we already hold (an uploaded API file) to services that take a MultipartFile. */
public class BytesMultipartFile implements MultipartFile {
    private final byte[] bytes;
    private final String name;
    private final String contentType;

    public BytesMultipartFile(byte[] bytes, String name, String contentType) {
        this.bytes = bytes;
        this.name = name;
        this.contentType = contentType;
    }

    @Override @NonNull public String getName() { return "file"; }
    @Override public String getOriginalFilename() { return name; }
    @Override public String getContentType() { return contentType; }
    @Override public boolean isEmpty() { return bytes.length == 0; }
    @Override public long getSize() { return bytes.length; }
    @Override @NonNull public byte[] getBytes() { return bytes; }
    @Override @NonNull public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
    @Override public void transferTo(@NonNull File dest) throws IOException { Files.write(dest.toPath(), bytes); }
}
