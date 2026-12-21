package com.university.proctoring.util;

import com.university.proctoring.exception.BadRequestException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.UUID;

@Service
public class StorageService {

    private static final Set<String> ALLOWED_IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "webp");
    private static final Set<String> ALLOWED_DOC_EXTENSIONS = Set.of("pdf", "doc", "docx");

    @Value("${app.storage.provider:LOCAL}")
    private String provider;

    @Value("${app.storage.local-dir:uploads}")
    private String localDir;

    public record StoredFile(String url, String provider, String originalFilename) {}

    public StoredFile storeImage(MultipartFile file, String folder) {
        return storeWithAllowlist(file, folder, ALLOWED_IMAGE_EXTENSIONS,
                "Only PNG, JPG, JPEG, or WEBP image files are permitted.");
    }

    public StoredFile storeDocument(MultipartFile file, String folder) {
        return storeWithAllowlist(file, folder, ALLOWED_DOC_EXTENSIONS,
                "Only PDF, DOC, or DOCX study material files are permitted.");
    }

    public void deleteLocalFileIfPresent(String url) {
        if (url == null || !url.startsWith("/uploads/")) {
            return;
        }
        try {
            String relative = url.substring("/uploads/".length());
            Path base = Paths.get(localDir).toAbsolutePath().normalize();
            Path target = base.resolve(relative).normalize();
            if (target.startsWith(base)) {
                Files.deleteIfExists(target);
            }
        } catch (IOException ignored) {
        }
    }

    private StoredFile storeWithAllowlist(
            MultipartFile file,
            String folder,
            Set<String> allowedExtensions,
            String errorMessage
    ) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Uploaded file cannot be empty.");
        }
        String cleanOriginal = StringUtils.cleanPath(
                file.getOriginalFilename() != null ? file.getOriginalFilename() : "file"
        );
        if (cleanOriginal.contains("..")) {
            throw new BadRequestException("Invalid file path detected.");
        }

        String ext = "";
        int dotIdx = cleanOriginal.lastIndexOf('.');
        if (dotIdx >= 0 && dotIdx < cleanOriginal.length() - 1) {
            ext = cleanOriginal.substring(dotIdx + 1).toLowerCase();
        }
        if (!allowedExtensions.contains(ext)) {
            throw new BadRequestException(errorMessage);
        }

        String safeFolder = folder.replaceAll("[^a-zA-Z0-9_-]", "");
        String storedName = UUID.randomUUID() + "." + ext;

        try {
            Path base = Paths.get(localDir).toAbsolutePath().normalize();
            Path targetDir = base.resolve(safeFolder).normalize();
            Files.createDirectories(targetDir);
            Path targetFile = targetDir.resolve(storedName).normalize();
            if (!targetFile.startsWith(targetDir)) {
                throw new BadRequestException("Invalid storage destination.");
            }
            Files.copy(file.getInputStream(), targetFile, StandardCopyOption.REPLACE_EXISTING);
            String publicUrl = "/uploads/" + safeFolder + "/" + storedName;
            return new StoredFile(publicUrl, provider, cleanOriginal);
        } catch (IOException ex) {
            throw new BadRequestException("Failed to store uploaded file: " + ex.getMessage());
        }
    }
}
