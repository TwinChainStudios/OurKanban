package com.twinchainstudios.ourkanban.service;

import com.twinchainstudios.ourkanban.exception.ForbiddenOperationException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;

/**
 * Drop-in replacement for ImageIO.read that checks the image's dimensions from its
 * header before decoding. A small file can declare a huge canvas ("decompression
 * bomb") and exhaust the server's memory when fully decoded.
 */
public final class SafeImageIO {

    /** About 50 megapixels, e.g. 8000 x 6250. Decoded as ARGB that is ~200 MB. */
    private static final long MAX_PIXELS = 50_000_000L;

    private SafeImageIO() {}

    /** Returns null when no reader supports the format, like ImageIO.read. */
    public static BufferedImage read(InputStream in) throws IOException {
        try (ImageInputStream iis = ImageIO.createImageInputStream(in)) {
            if (iis == null) {
                return null;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels > MAX_PIXELS) {
                    throw new ForbiddenOperationException("Image is too large (maximum is about 50 megapixels)");
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }
}
