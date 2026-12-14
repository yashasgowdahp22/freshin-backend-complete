package com.freshin.backend.service;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

import jakarta.persistence.EntityManager;

import org.hibernate.Hibernate;
import org.hibernate.JDBCException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.CartItemRequestDTO;
import com.freshin.backend.dto.requestDTO.CartItemUpdateRequestDTO;
import com.freshin.backend.dto.responseDTO.CartItemResponseDTO;
import com.freshin.backend.dto.responseDTO.CartResponseDTO;
import com.freshin.backend.entity.Cart;
import com.freshin.backend.entity.CartItem;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.repository.CartItemRepository;
import com.freshin.backend.repository.CartRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.VendorListingRepository;
import com.freshin.backend.security.SecurityUtils;

@Service
public class CartService {

    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final VendorListingRepository vendorListingRepository;
    private final MarketRepository marketRepository;
    private final UserRepository userRepository;
    private final SecurityUtils securityUtils;
    private final EntityManager entityManager;
    private final TransactionTemplate writeTxTemplate;
    private final TransactionTemplate readOnlyTxTemplate;

    public CartService(
            CartRepository cartRepository,
            CartItemRepository cartItemRepository,
            VendorListingRepository vendorListingRepository,
            MarketRepository marketRepository,
            UserRepository userRepository,
            SecurityUtils securityUtils,
            EntityManager entityManager,
            TransactionTemplate transactionTemplate) {
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.vendorListingRepository = vendorListingRepository;
        this.marketRepository = marketRepository;
        this.userRepository = userRepository;
        this.securityUtils = securityUtils;
        this.entityManager = entityManager;
        this.writeTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.writeTxTemplate.setReadOnly(false);

        this.readOnlyTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.readOnlyTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.readOnlyTxTemplate.setReadOnly(true);
    }

    public CartResponseDTO getMyCart() {
        Long userId = securityUtils.getCurrentUserId();
        CartResponseDTO existing = readOnlyTxTemplate.execute(status ->
                cartRepository.findByUserIdWithItems(userId)
                        .map(cart -> {
                            User user = cart.getUser() != null ? cart.getUser() : findUserEntity(userId);
                            return toCartResponseDTO(cart, user.getPreferredMarket());
                        })
                        .orElse(null));
        if (existing != null) {
            return existing;
        }

        return executeWithCartCreationRetry(() -> writeTxTemplate.execute(status -> {
            CartAndItems locked = lockOrCreateCart(userId);
            User user = findUserEntity(userId);
            return toCartResponseDTO(locked.cart(), locked.items(), user.getPreferredMarket());
        }));
    }

    public CartResponseDTO addItem(CartItemRequestDTO request) {
        Long userId = securityUtils.getCurrentUserId();
        return executeWithCartCreationRetry(() -> writeTxTemplate.execute(status -> {
            CartAndItems locked = lockOrCreateCart(userId);
            Cart cart = locked.cart();
            List<CartItem> lockedItems = new ArrayList<>(locked.items());
            User user = findUserEntity(userId);

            VendorListing listing = resolveTargetListing(request, user, lockedItems);
            validateListingPurchasable(listing);

            Market cartMarket = resolveCartMarket(lockedItems);
            if (cartMarket != null && !cartMarket.getId().equals(listing.getMarket().getId())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Cart contains items from " + cartMarket.getLabel()
                                + ". Clear your cart before adding items from another market.");
            }

            CartItem item = lockedItems.stream()
                    .filter(ci -> ci.getVendorListing() != null
                            && ci.getVendorListing().getId().equals(listing.getId()))
                    .findFirst()
                    .orElse(null);

            int existingQuantity = item != null ? item.getQuantity() : 0;
            int requestedTotal = existingQuantity + request.getQuantity();
            int availableStock = listing.getStockQuantity() != null ? listing.getStockQuantity() : 0;
            if (requestedTotal > availableStock) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Requested quantity (" + requestedTotal + ") exceeds available stock (" + availableStock + ")");
            }

            if (item == null) {
                item = new CartItem();
                item.setCart(cart);
                item.setVendorListing(listing);
                item.setQuantity(requestedTotal);
                item = cartItemRepository.saveAndFlush(item);
                lockedItems.add(item);
                if (Hibernate.isInitialized(cart.getItems())) {
                    cart.getItems().add(item);
                }
            } else {
                item.setQuantity(requestedTotal);
                item = cartItemRepository.saveAndFlush(item);
            }

            return toCartResponseDTO(cart, lockedItems, user.getPreferredMarket());
        }));
    }

    public CartResponseDTO updateItemQuantity(Long cartItemId, CartItemUpdateRequestDTO request) {
        Long userId = securityUtils.getCurrentUserId();
        return writeTxTemplate.execute(status -> {
            Cart cart = cartRepository.findByUserIdForUpdate(userId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cart item not found"));
            List<CartItem> lockedItems = new ArrayList<>(cartItemRepository.findByCartIdForUpdate(cart.getId()));
            CartItem item = lockedItems.stream()
                    .filter(ci -> ci.getId().equals(cartItemId))
                    .findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cart item not found"));

            User user = findUserEntity(userId);
            if (request.getQuantity() == 0) {
                lockedItems.removeIf(ci -> ci.getId().equals(item.getId()));
                if (Hibernate.isInitialized(cart.getItems())) {
                    cart.getItems().removeIf(ci -> ci.getId().equals(item.getId()));
                }
                cartItemRepository.delete(item);
                cartItemRepository.flush();
            } else {
                VendorListing listing = vendorListingRepository.findByIdForUpdate(item.getVendorListing().getId())
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vendor listing not found"));
                item.setVendorListing(listing);
                validateListingPurchasable(listing);
                int availableStock = listing.getStockQuantity() != null ? listing.getStockQuantity() : 0;
                if (request.getQuantity() > availableStock) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Requested quantity (" + request.getQuantity()
                                    + ") exceeds available stock (" + availableStock + ")");
                }
                item.setQuantity(request.getQuantity());
                cartItemRepository.saveAndFlush(item);
            }

            return toCartResponseDTO(cart, lockedItems, user.getPreferredMarket());
        });
    }

    public CartResponseDTO removeItem(Long cartItemId) {
        Long userId = securityUtils.getCurrentUserId();
        return writeTxTemplate.execute(status -> {
            Cart cart = cartRepository.findByUserIdForUpdate(userId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cart item not found"));
            List<CartItem> lockedItems = new ArrayList<>(cartItemRepository.findByCartIdForUpdate(cart.getId()));
            CartItem item = lockedItems.stream()
                    .filter(ci -> ci.getId().equals(cartItemId))
                    .findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cart item not found"));

            User user = findUserEntity(userId);
            lockedItems.removeIf(ci -> ci.getId().equals(item.getId()));
            if (Hibernate.isInitialized(cart.getItems())) {
                cart.getItems().removeIf(ci -> ci.getId().equals(item.getId()));
            }
            cartItemRepository.delete(item);
            cartItemRepository.flush();

            return toCartResponseDTO(cart, lockedItems, user.getPreferredMarket());
        });
    }

    public CartResponseDTO clearCart() {
        Long userId = securityUtils.getCurrentUserId();
        return executeWithCartCreationRetry(() -> writeTxTemplate.execute(status -> {
            CartAndItems locked = lockOrCreateCart(userId);
            Cart cart = locked.cart();
            User user = findUserEntity(userId);

            if (!locked.items().isEmpty()) {
                if (Hibernate.isInitialized(cart.getItems())) {
                    cart.getItems().clear();
                }
                cartItemRepository.deleteByCartId(cart.getId());
                cartItemRepository.flush();
            }
            return toCartResponseDTO(cart, List.of(), user.getPreferredMarket());
        }));
    }

    private CartResponseDTO executeWithCartCreationRetry(Supplier<CartResponseDTO> writeOperation) {
        boolean outerTransactionActive = TransactionSynchronizationManager.isActualTransactionActive();
        int maxAttempts = 3;
        for (int attempt = 1; ; attempt++) {
            try {
                return writeOperation.get();
            } catch (DataIntegrityViolationException ex) {
                if (attempt >= maxAttempts
                        || outerTransactionActive
                        || TransactionSynchronizationManager.isActualTransactionActive()
                        || !isCartUserUniqueViolation(ex)) {
                    throw ex;
                }
            } catch (CannotAcquireLockException ex) {
                if (attempt >= maxAttempts
                        || outerTransactionActive
                        || TransactionSynchronizationManager.isActualTransactionActive()
                        || !isCartCreationDeadlock(ex)) {
                    throw ex;
                }
            }
        }
    }

    private CartAndItems lockOrCreateCart(Long userId) {
        // Acquire Cart PESSIMISTIC_WRITE first whenever the Cart row exists
        Optional<Cart> existingCartOpt = cartRepository.findByUserIdForUpdate(userId);
        if (existingCartOpt.isPresent()) {
            Cart cart = existingCartOpt.get();
            List<CartItem> lockedItems = cartItemRepository.findByCartIdForUpdate(cart.getId());
            return new CartAndItems(cart, lockedItems);
        }

        User user = findUserEntity(userId);
        Cart created = new Cart();
        created.setUser(user);
        Cart saved = cartRepository.saveAndFlush(created);
        List<CartItem> lockedItems = cartItemRepository.findByCartIdForUpdate(saved.getId());
        return new CartAndItems(saved, lockedItems);
    }

    private boolean isCartUserUniqueViolation(DataIntegrityViolationException ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof ConstraintViolationException cve) {
                String constraintName = cve.getConstraintName();
                if (constraintName != null && !constraintName.isBlank()) {
                    String upperConstraint = constraintName.toUpperCase(Locale.ROOT);
                    if (upperConstraint.contains("UK_CART_USER")) {
                        return true;
                    }
                    if (upperConstraint.contains("UK_CART_LISTING") || upperConstraint.contains("FK_")) {
                        return false;
                    }
                }
                SQLException nestedSql = cve.getSQLException();
                if (nestedSql != null && isCartUserDuplicateSqlException(nestedSql)) {
                    return true;
                }
            }
            if (cursor instanceof SQLException sqlEx && isCartUserDuplicateSqlException(sqlEx)) {
                return true;
            }
            cursor = cursor.getCause();
        }
        String topMsg = ex.getMessage() != null ? ex.getMessage().toUpperCase(Locale.ROOT) : "";
        return topMsg.contains("UK_CART_USER");
    }

    private boolean isCartUserDuplicateSqlException(SQLException sqlEx) {
        String sqlState = sqlEx.getSQLState();
        boolean isDuplicateKey = "23505".equals(sqlState)
                || ("23000".equals(sqlState) && sqlEx.getErrorCode() == 1062);
        if (!isDuplicateKey) {
            return false;
        }
        String msg = sqlEx.getMessage() != null ? sqlEx.getMessage().toUpperCase(Locale.ROOT) : "";
        if (msg.contains("CART_ITEMS") || msg.contains("UK_CART_LISTING") || msg.contains("FK_")) {
            return false;
        }
        return msg.contains("UK_CART_USER")
                || ((msg.contains("CARTS(USER_ID") || msg.contains("ON PUBLIC.CARTS("))
                && msg.contains("USER_ID"));
    }

    private boolean isCartCreationDeadlock(CannotAcquireLockException ex) {
        String topMsg = ex.getMessage() != null ? ex.getMessage().toUpperCase(Locale.ROOT) : "";
        boolean referencesCartInsert = topMsg.contains("INSERT INTO CARTS") && !topMsg.contains("CART_ITEMS");
        boolean hasDeadlockSqlState = false;
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof JDBCException jdbcEx) {
                String sql = jdbcEx.getSQL() != null ? jdbcEx.getSQL().toUpperCase(Locale.ROOT) : "";
                if (sql.contains("INSERT INTO CARTS") && !sql.contains("CART_ITEMS")) {
                    referencesCartInsert = true;
                }
            }
            if (cursor instanceof SQLException sqlEx) {
                if ("40001".equals(sqlEx.getSQLState()) || sqlEx.getErrorCode() == 1213) {
                    hasDeadlockSqlState = true;
                }
            }
            cursor = cursor.getCause();
        }
        return referencesCartInsert && hasDeadlockSqlState;
    }

    public CartResponseDTO toCartResponseDTO(Cart cart, Market preferredMarket) {
        return toCartResponseDTO(cart, cart.getItems(), preferredMarket);
    }

    private CartResponseDTO toCartResponseDTO(Cart cart, List<CartItem> items, Market preferredMarket) {
        CartResponseDTO dto = new CartResponseDTO();
        dto.setId(cart.getId());

        List<CartItemResponseDTO> itemDTOs = new ArrayList<>();
        int totalItems = 0;
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal totalSavings = BigDecimal.ZERO;
        Market resolvedMarket = null;

        for (CartItem item : items) {
            VendorListing listing = item.getVendorListing();
            if (resolvedMarket == null && listing != null) {
                resolvedMarket = listing.getMarket();
            }

            CartItemResponseDTO itemDTO = toCartItemResponseDTO(item);
            itemDTOs.add(itemDTO);

            totalItems += item.getQuantity();
            subtotal = subtotal.add(itemDTO.getSubtotal());

            if (listing != null && listing.getOriginalPrice() != null
                    && listing.getOriginalPrice().compareTo(listing.getPrice()) > 0) {
                BigDecimal itemSaving = listing.getOriginalPrice()
                        .subtract(listing.getPrice())
                        .multiply(BigDecimal.valueOf(item.getQuantity()));
                totalSavings = totalSavings.add(itemSaving);
            }
        }

        Market displayMarket = resolvedMarket != null ? resolvedMarket : preferredMarket;
        if (displayMarket != null) {
            dto.setMarketId(displayMarket.getId());
            dto.setMarketCode(displayMarket.getCode());
            dto.setMarketName(displayMarket.getLabel());
        }

        dto.setItems(itemDTOs);
        dto.setTotalItems(totalItems);
        dto.setSubtotal(subtotal);
        dto.setTotalSavings(totalSavings);
        dto.setTotalAmount(subtotal);
        return dto;
    }

    private CartItemResponseDTO toCartItemResponseDTO(CartItem item) {
        VendorListing listing = item.getVendorListing();
        BigDecimal unitPrice = listing.getPrice();
        BigDecimal lineSubtotal = unitPrice.multiply(BigDecimal.valueOf(item.getQuantity()));

        CartItemResponseDTO dto = new CartItemResponseDTO();
        dto.setId(item.getId());
        dto.setVendorListingId(listing.getId());
        if (listing.getProduct() != null) {
            dto.setProductId(listing.getProduct().getId());
            dto.setProductName(listing.getProduct().getName());
            dto.setImageUrl(listing.getProduct().getImageUrl());
            dto.setOrganic(listing.getProduct().getOrganic());
        }
        if (listing.getSupplier() != null) {
            dto.setSupplierId(listing.getSupplier().getId());
            dto.setSupplierName(listing.getSupplier().getName());
        }
        dto.setUnit(listing.getUnit());
        dto.setUnitPrice(unitPrice);
        dto.setOriginalPrice(listing.getOriginalPrice());
        dto.setQuantity(item.getQuantity());
        dto.setSubtotal(lineSubtotal);
        dto.setStockQuantity(listing.getStockQuantity());
        dto.setAvailable(Boolean.TRUE.equals(listing.getAvailable())
                && listing.getStockQuantity() != null
                && listing.getStockQuantity() > 0);
        return dto;
    }

    private VendorListing resolveTargetListing(
            CartItemRequestDTO request,
            User user,
            List<CartItem> lockedItems) {
        Long targetListingId = request.resolveListingId();
        if (targetListingId == null) {
            Long targetMarketId = request.getMarketId();
            if (targetMarketId == null) {
                Market cartMarket = resolveCartMarket(lockedItems);
                if (cartMarket != null) {
                    targetMarketId = cartMarket.getId();
                } else if (user.getPreferredMarket() != null) {
                    targetMarketId = user.getPreferredMarket().getId();
                } else {
                    targetMarketId = marketRepository.findByActiveTrueOrderByIdAsc()
                            .stream()
                            .findFirst()
                            .map(Market::getId)
                            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No active market found"));
                }
            }

            List<Long> candidateIds = vendorListingRepository
                    .findActiveIdsByProductIdAndMarketId(request.getProductId(), targetMarketId);
            if (candidateIds.isEmpty()) {
                throw new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Product is not available in the selected market");
            }
            targetListingId = candidateIds.get(0);
        }

        final Long listingIdToLock = targetListingId;
        CartItem initializedExisting = null;
        for (CartItem ci : lockedItems) {
            if (ci.getVendorListing() != null
                    && listingIdToLock.equals(ci.getVendorListing().getId())
                    && Hibernate.isInitialized(ci.getVendorListing())) {
                entityManager.detach(ci.getVendorListing());
                initializedExisting = ci;
                break;
            }
        }

        VendorListing lockedListing = vendorListingRepository.findByIdForUpdate(listingIdToLock)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vendor listing not found"));
        if (initializedExisting != null) {
            initializedExisting.setVendorListing(lockedListing);
        }
        return lockedListing;
    }

    private void validateListingPurchasable(VendorListing listing) {
        if (listing == null || !Boolean.TRUE.equals(listing.getAvailable())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected vendor listing is currently unavailable");
        }
        if (listing.getMarket() == null || !Boolean.TRUE.equals(listing.getMarket().getActive())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected market is not active");
        }
        if (listing.getProduct() == null || !Boolean.TRUE.equals(listing.getProduct().getActive())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Product is currently unavailable");
        }
        if (listing.getStockQuantity() == null || listing.getStockQuantity() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected product is out of stock");
        }
    }

    private Market resolveCartMarket(List<CartItem> items) {
        if (items == null || items.isEmpty()) {
            return null;
        }
        for (CartItem item : items) {
            if (item.getVendorListing() != null && item.getVendorListing().getMarket() != null) {
                return item.getVendorListing().getMarket();
            }
        }
        return null;
    }

    private User findUserEntity(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }

    private record CartAndItems(Cart cart, List<CartItem> items) {
    }
}
