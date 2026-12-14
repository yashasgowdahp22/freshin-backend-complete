package com.freshin.backend.service;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.WishlistRequestDTO;
import com.freshin.backend.dto.responseDTO.WishlistResponseDTO;
import com.freshin.backend.entity.Product;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.Wishlist;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.WishlistRepository;
import com.freshin.backend.security.SecurityUtils;

@Service
public class WishlistService {

    private final WishlistRepository wishlistRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final SecurityUtils securityUtils;
    private final TransactionTemplate requiresNewReadTxTemplate;

    public WishlistService(
            WishlistRepository wishlistRepository,
            UserRepository userRepository,
            ProductRepository productRepository,
            SecurityUtils securityUtils,
            TransactionTemplate transactionTemplate) {
        this.wishlistRepository = wishlistRepository;
        this.userRepository = userRepository;
        this.productRepository = productRepository;
        this.securityUtils = securityUtils;
        this.requiresNewReadTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.requiresNewReadTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewReadTxTemplate.setReadOnly(true);
    }

    @Transactional(readOnly = true)
    public List<WishlistResponseDTO> getMyWishlist() {
        Long userId = securityUtils.getCurrentUserId();
        return wishlistRepository.findByUserIdWithProduct(userId)
                .stream()
                .map(this::toWishlistResponseDTO)
                .toList();
    }

    @Transactional
    public WishlistResponseDTO addToWishlist(WishlistRequestDTO request) {
        Long userId = securityUtils.getCurrentUserId();
        Optional<Wishlist> existing = wishlistRepository.findByUserIdAndProductId(userId, request.getProductId());
        if (existing.isPresent()) {
            return toWishlistResponseDTO(existing.get());
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        Product product = productRepository.findById(request.getProductId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
        if (!Boolean.TRUE.equals(product.getActive())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Inactive product cannot be added to wishlist");
        }

        Wishlist wishlist = new Wishlist();
        wishlist.setUser(user);
        wishlist.setProduct(product);
        try {
            return toWishlistResponseDTO(wishlistRepository.saveAndFlush(wishlist));
        } catch (DataIntegrityViolationException ex) {
            if (isForeignKeyWishlistProductViolation(ex)) {
                Boolean productExists = requiresNewReadTxTemplate.execute(
                        status -> productRepository.existsById(request.getProductId()));
                if (!Boolean.TRUE.equals(productExists)) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
                }
            }
            throw ex;
        }
    }

    private boolean isForeignKeyWishlistProductViolation(DataIntegrityViolationException ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof ConstraintViolationException cve) {
                String constraintName = cve.getConstraintName();
                if (constraintName != null && !constraintName.isBlank()) {
                    String upper = constraintName.toUpperCase(Locale.ROOT);
                    if (upper.contains("FK_WISHLIST_PRODUCT")) {
                        return true;
                    }
                    if (upper.contains("UK_WISHLIST_USER_PRODUCT") || upper.contains("FK_WISHLIST_USER")) {
                        return false;
                    }
                }
                SQLException nestedSql = cve.getSQLException();
                if (nestedSql != null && isWishlistProductForeignKeySqlException(nestedSql)) {
                    return true;
                }
            }
            if (cursor instanceof SQLException sqlEx && isWishlistProductForeignKeySqlException(sqlEx)) {
                return true;
            }
            cursor = cursor.getCause();
        }
        String topMsg = ex.getMessage() != null ? ex.getMessage().toUpperCase(Locale.ROOT) : "";
        return topMsg.contains("FK_WISHLIST_PRODUCT");
    }

    private boolean isWishlistProductForeignKeySqlException(SQLException sqlEx) {
        String sqlState = sqlEx.getSQLState();
        boolean isForeignKeyError = "23506".equals(sqlState)
                || ("23000".equals(sqlState) && sqlEx.getErrorCode() == 1452);
        if (!isForeignKeyError) {
            return false;
        }
        String msg = sqlEx.getMessage() != null ? sqlEx.getMessage().toUpperCase(Locale.ROOT) : "";
        if (msg.contains("FK_WISHLIST_USER")) {
            return false;
        }
        return msg.contains("FK_WISHLIST_PRODUCT")
                || (msg.contains("PRODUCT_ID") && msg.contains("PRODUCTS"));
    }

    @Transactional
    public void removeFromWishlist(Long productId) {
        Long userId = securityUtils.getCurrentUserId();
        wishlistRepository.deleteByUserIdAndProductId(userId, productId);
    }

    @Transactional(readOnly = true)
    public boolean isInWishlist(Long productId) {
        Long userId = securityUtils.getCurrentUserId();
        return wishlistRepository.existsByUserIdAndProductId(userId, productId);
    }

    public WishlistResponseDTO toWishlistResponseDTO(Wishlist wishlist) {
        WishlistResponseDTO dto = new WishlistResponseDTO();
        dto.setId(wishlist.getId());
        dto.setCreatedAt(wishlist.getCreatedAt());
        if (wishlist.getProduct() != null) {
            Product product = wishlist.getProduct();
            dto.setProductId(product.getId());
            dto.setProductName(product.getName());
            dto.setImageUrl(product.getImageUrl());
            if (product.getCategory() != null) {
                dto.setCategoryName(product.getCategory().getName());
            }
            if (product.getSubcategory() != null) {
                dto.setSubcategoryName(product.getSubcategory().getName());
            }
            dto.setOrganic(product.getOrganic());
            dto.setActive(product.getActive());
        }
        return dto;
    }
}
