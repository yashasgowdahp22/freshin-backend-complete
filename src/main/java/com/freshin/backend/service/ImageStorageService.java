package com.freshin.backend.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.ImageUploadRequestDTO;

@Service
public class ImageStorageService {

    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("png", "jpg", "jpeg", "webp", "gif");

    private final Path uploadRoot;

    public ImageStorageService(@Value("${app.upload.dir:uploads}") String uploadDir) {
        this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
    }

    public String storeBase64Image(ImageUploadRequestDTO request) {
        if (request == null || request.getBase64() == null || request.getBase64().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image payload is required");
        }

        String rawPayload = request.getBase64().trim();
        String declaredExtension = extractExtension(request.getFilename());
        String encodedData = rawPayload;

        int commaIndex = rawPayload.indexOf(',');
        if (rawPayload.startsWith("data:") && commaIndex > 0) {
            String metadata = rawPayload.substring(5, commaIndex).toLowerCase();
            if (!metadata.contains("image/") || !metadata.contains(";base64")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported image data URI format");
            }
            if (declaredExtension == null) {
                declaredExtension = extensionFromMime(metadata);
            }
            encodedData = rawPayload.substring(commaIndex + 1);
        }

        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(encodedData.replaceAll("\\s+", ""));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid base64 image data");
        }

        return writeValidatedImage(decoded, declaredExtension);
    }

    public String storeMultipartImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image file is required");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image size exceeds 5 MB limit");
        }

        String extension = extractExtension(file.getOriginalFilename());
        if (extension == null && file.getContentType() != null) {
            extension = extensionFromMime(file.getContentType().toLowerCase());
        }

        try {
            return writeValidatedImage(file.getBytes(), extension);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to read uploaded image");
        }
    }

    public void deleteStoredImage(String imageUrl) {
        if (imageUrl == null || !imageUrl.startsWith("/uploads/")) {
            return;
        }
        String fileName = imageUrl.substring("/uploads/".length());
        if (fileName.isBlank() || fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            return;
        }
        Path target = uploadRoot.resolve(fileName).normalize();
        if (!target.startsWith(uploadRoot)) {
            return;
        }
        try {
            Files.deleteIfExists(target);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to delete stored image");
        }
    }

    private String writeValidatedImage(byte[] bytes, String declaredExtension) {
        if (bytes.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image content cannot be empty");
        }
        if (bytes.length > MAX_IMAGE_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image size exceeds 5 MB limit");
        }

        String detectedExtension = detectImageExtension(bytes);
        if (detectedExtension == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unsupported image binary format; allowed types are PNG, JPEG, WEBP, GIF");
        }
        if (declaredExtension != null && !ALLOWED_EXTENSIONS.contains(declaredExtension)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported image file extension");
        }

        String finalExtension = detectedExtension;
        String storedFileName = UUID.randomUUID() + "." + finalExtension;

        try {
            Files.createDirectories(uploadRoot);
            Path target = uploadRoot.resolve(storedFileName).normalize();
            if (!target.startsWith(uploadRoot)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid storage path");
            }
            Files.write(target, bytes);
            return "/uploads/" + storedFileName;
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to store uploaded image");
        }
    }

    private String extractExtension(String filename) {
        if (filename == null) {
            return null;
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return null;
        }
        String ext = filename.substring(dot + 1).trim().toLowerCase();
        return ext.isEmpty() ? null : ext;
    }

    private String extensionFromMime(String mime) {
        if (mime.contains("png")) {
            return "png";
        }
        if (mime.contains("jpeg") || mime.contains("jpg")) {
            return "jpg";
        }
        if (mime.contains("webp")) {
            return "webp";
        }
        if (mime.contains("gif")) {
            return "gif";
        }
        return null;
    }

    private String detectImageExtension(byte[] bytes) {
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A) {
            return "png";
        }
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if (bytes.length >= 6
                && bytes[0] == 'G'
                && bytes[1] == 'I'
                && bytes[2] == 'F'
                && bytes[3] == '8'
                && (bytes[4] == '7' || bytes[4] == '9')
                && bytes[5] == 'a') {
            return "gif";
        }
        if (bytes.length >= 12
                && bytes[0] == 'R'
                && bytes[1] == 'I'
                && bytes[2] == 'F'
                && bytes[3] == 'F'
                && bytes[8] == 'W'
                && bytes[9] == 'E'
                && bytes[10] == 'B'
                && bytes[11] == 'P') {
            return "webp";
        }
        return null;
    }
}
