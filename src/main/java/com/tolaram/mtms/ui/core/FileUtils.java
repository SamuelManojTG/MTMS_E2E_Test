package com.tolaram.mtms.ui.core;

import com.tolaram.mtms.exceptions.FrameworkException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Resolves test files from the classpath first and the file system second, so the same relative name
 * works from an IDE, from Maven and from a container.
 */
public final class FileUtils {

    private FileUtils() {
    }

    /** @throws FrameworkException when the file is on neither the classpath nor the file system */
    public static File getFile(String relativePath) {
        URL resource = Thread.currentThread().getContextClassLoader().getResource(relativePath);
        if (resource != null && "file".equals(resource.getProtocol())) {
            try {
                return new File(resource.toURI());
            } catch (URISyntaxException e) {
                throw new FrameworkException("Invalid resource location for " + relativePath, e);
            }
        }
        Path onDisk = Paths.get(relativePath);
        if (Files.isRegularFile(onDisk)) {
            return onDisk.toFile();
        }
        throw new FrameworkException("File not found on the classpath or file system: " + relativePath);
    }

    public static String getAbsolutePath(String relativePath) {
        return getFile(relativePath).getAbsolutePath();
    }

    /** Opens a stream for a classpath resource (works inside jars too) or a file-system path. */
    public static InputStream getStream(String relativePath) {
        InputStream stream = Thread.currentThread().getContextClassLoader().getResourceAsStream(relativePath);
        if (stream != null) {
            return stream;
        }
        try {
            return Files.newInputStream(Paths.get(relativePath));
        } catch (IOException e) {
            throw new FrameworkException("File not found on the classpath or file system: " + relativePath, e);
        }
    }
}
