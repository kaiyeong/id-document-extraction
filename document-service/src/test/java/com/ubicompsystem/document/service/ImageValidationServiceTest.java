package com.ubicompsystem.document.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.exception.DocumentServiceException;
import com.ubicompsystem.document.model.ErrorCode;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class ImageValidationServiceTest {

    private ImageValidationService validator;

    @Before
    public void setUp() {
        ServiceConfig config = new ServiceConfig();
        ReflectionTestUtils.setField(config, "maxUploadBytes", 1048576L);
        ReflectionTestUtils.setField(config, "minImageWidth", 200);
        ReflectionTestUtils.setField(config, "minImageHeight", 200);
        ReflectionTestUtils.setField(config, "maxImageWidth", 5000);
        ReflectionTestUtils.setField(config, "maxImageHeight", 5000);
        validator = new ImageValidationService(config);
    }

    @Test
    public void validPngPasses() throws Exception {
        byte[] png = makePng(400, 300);
        ImageValidationService.ValidatedImageDimensions dims = validator.validate(png, "image/png");
        assertEquals(400, dims.getWidth());
        assertEquals(300, dims.getHeight());
    }

    @Test
    public void invalidBytesThrowsInvalidImage() {
        try {
            validator.validate("not-an-image".getBytes(), "image/png");
            fail("Expected DocumentServiceException");
        } catch (DocumentServiceException ex) {
            assertEquals(ErrorCode.INVALID_IMAGE, ex.getErrorCode());
        }
    }

    @Test
    public void unsupportedMimeThrowsInvalidImage() throws Exception {
        byte[] png = makePng(300, 300);
        try {
            validator.validate(png, "application/pdf");
            fail("Expected DocumentServiceException");
        } catch (DocumentServiceException ex) {
            assertEquals(ErrorCode.INVALID_IMAGE, ex.getErrorCode());
        }
    }

    @Test
    public void tooSmallImageThrowsQualityTooLow() throws Exception {
        byte[] png = makePng(100, 100);
        try {
            validator.validate(png, "image/png");
            fail("Expected DocumentServiceException");
        } catch (DocumentServiceException ex) {
            assertEquals(ErrorCode.IMAGE_QUALITY_TOO_LOW, ex.getErrorCode());
        }
    }

    @Test
    public void oversizePayloadThrowsImageTooLarge() {
        byte[] huge = new byte[1048577];
        try {
            validator.validate(huge, "image/png");
            fail("Expected DocumentServiceException");
        } catch (DocumentServiceException ex) {
            assertEquals(ErrorCode.IMAGE_TOO_LARGE, ex.getErrorCode());
        }
    }

    private static byte[] makePng(int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }
}
