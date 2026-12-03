package com.ubicompsystem.document.service;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.exception.DocumentServiceException;
import com.ubicompsystem.document.model.ErrorCode;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class ImageValidationService {

    private static final Set<String> ALLOWED_MIME_TYPES = new HashSet<String>(Arrays.asList(
            "image/jpeg", "image/jpg", "image/png", "image/webp", "image/tiff", "image/bmp"
    ));

    private final ServiceConfig config;

    @Autowired
    public ImageValidationService(ServiceConfig config) {
        this.config = config;
    }

    public static class ValidatedImageDimensions {
        private final int width;
        private final int height;

        public ValidatedImageDimensions(int width, int height) {
            this.width = width;
            this.height = height;
        }

        public int getWidth() {
            return width;
        }

        public int getHeight() {
            return height;
        }
    }

    public ValidatedImageDimensions validate(byte[] bytes, String contentType) {
        if (bytes == null || bytes.length == 0) {
            throw new DocumentServiceException(ErrorCode.INVALID_IMAGE, "Uploaded file is empty.");
        }
        if (bytes.length > config.getMaxUploadBytes()) {
            throw new DocumentServiceException(
                    ErrorCode.IMAGE_TOO_LARGE,
                    "Image exceeds maximum allowed upload size of " + config.getMaxUploadBytes() + " bytes."
            );
        }

        if (contentType != null && !contentType.trim().isEmpty()) {
            String normalized = contentType.split(";")[0].trim().toLowerCase();
            if (!"application/octet-stream".equals(normalized) && !ALLOWED_MIME_TYPES.contains(normalized)) {
                throw new DocumentServiceException(
                        ErrorCode.INVALID_IMAGE,
                        "Unsupported content type: " + normalized
                );
            }
        }

        BufferedImage decoded;
        try {
            decoded = ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException ex) {
            throw new DocumentServiceException(ErrorCode.INVALID_IMAGE, "Failed to decode image bytes.", ex);
        }

        if (decoded == null) {
            throw new DocumentServiceException(ErrorCode.INVALID_IMAGE, "File content is not a valid readable image.");
        }

        int width = decoded.getWidth();
        int height = decoded.getHeight();
        if (width < config.getMinImageWidth() || height < config.getMinImageHeight()) {
            throw new DocumentServiceException(
                    ErrorCode.IMAGE_QUALITY_TOO_LOW,
                    "Image dimensions (" + width + "x" + height + ") are below minimum required ("
                            + config.getMinImageWidth() + "x" + config.getMinImageHeight() + ")."
            );
        }
        if (width > config.getMaxImageWidth() || height > config.getMaxImageHeight()) {
            throw new DocumentServiceException(
                    ErrorCode.IMAGE_TOO_LARGE,
                    "Image dimensions (" + width + "x" + height + ") exceed maximum allowed ("
                            + config.getMaxImageWidth() + "x" + config.getMaxImageHeight() + ")."
            );
        }

        return new ValidatedImageDimensions(width, height);
    }
}
