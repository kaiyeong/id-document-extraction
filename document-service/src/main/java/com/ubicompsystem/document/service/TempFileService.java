package com.ubicompsystem.document.service;

import com.ubicompsystem.document.config.ServiceConfig;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class TempFileService {

    private static final Logger log = LoggerFactory.getLogger(TempFileService.class);
    private final ServiceConfig config;

    @Autowired
    public TempFileService(ServiceConfig config) {
        this.config = config;
    }

    public File createTempFile(String requestId, byte[] bytes) throws IOException {
        File tempFile = File.createTempFile("doc-" + requestId + "-", ".img");
        try (FileOutputStream fos = new FileOutputStream(tempFile)) {
            fos.write(bytes);
        }
        return tempFile;
    }

    public void deleteQuietly(File tempFile) {
        if (tempFile != null && !config.isStorageEnabled() && tempFile.exists()) {
            if (!tempFile.delete()) {
                log.warn("Failed to delete temporary file {}", tempFile.getName());
            }
        }
    }
}
