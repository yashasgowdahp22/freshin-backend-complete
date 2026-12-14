package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.InventoryAdjustmentRequestDTO;
import com.freshin.backend.dto.requestDTO.ProductRequestDTO;
import com.freshin.backend.dto.requestDTO.VendorListingRequestDTO;
import com.freshin.backend.dto.responseDTO.InventoryMovementResponseDTO;
import com.freshin.backend.dto.responseDTO.PagedResponseDTO;
import com.freshin.backend.dto.responseDTO.ProductResponseDTO;
import com.freshin.backend.dto.responseDTO.VendorListingResponseDTO;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.OrderItem;
import com.freshin.backend.entity.Subcategory;
import com.freshin.backend.entity.Supplier;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.SubcategoryRepository;
import com.freshin.backend.repository.SupplierRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.VendorListingRepository;
import com.freshin.backend.security.CustomUserDetails;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ProductAndInventoryServiceTest {

    @Autowired
    private ProductService productService;
    @Autowired
    private VendorListingService vendorListingService;
    @Autowired
    private InventoryService inventoryService;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private SubcategoryRepository subcategoryRepository;
    @Autowired
    private SupplierRepository supplierRepository;
    @Autowired
    private MarketRepository marketRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private VendorListingRepository vendorListingRepository;
    @Autowired
    private OrderRepository orderRepository;

    private Market marketHyd;
    private Category fruitsCategory;
    private Category vegetablesCategory;
    private Subcategory applesSubcategory;
    private Subcategory leafySubcategory;
    private Supplier supplier;
    private User adminUser;

    @BeforeEach
    void setUp() {
        marketHyd = new Market();
        marketHyd.setCode("HYD");
        marketHyd.setName("Hyderabad");
        marketHyd.setLabel("Hyderabad, Telangana");
        marketHyd.setHubName("Bowenpally Hub");
        marketHyd.setCity("Hyderabad");
        marketHyd.setState("Telangana");
        marketHyd.setPincode("500009");
        marketHyd.setActive(true);
        marketHyd = marketRepository.save(marketHyd);

        fruitsCategory = new Category();
        fruitsCategory.setName("Fruits");
        fruitsCategory.setGroupName("Fresh Fruits");
        fruitsCategory.setEnabled(true);
        fruitsCategory = categoryRepository.save(fruitsCategory);

        vegetablesCategory = new Category();
        vegetablesCategory.setName("Vegetables");
        vegetablesCategory.setGroupName("Fresh Vegetables");
        vegetablesCategory.setEnabled(true);
        vegetablesCategory = categoryRepository.save(vegetablesCategory);

        applesSubcategory = new Subcategory();
        applesSubcategory.setCategory(fruitsCategory);
        applesSubcategory.setName("Apples");
        applesSubcategory.setEnabled(true);
        applesSubcategory = subcategoryRepository.save(applesSubcategory);

        leafySubcategory = new Subcategory();
        leafySubcategory.setCategory(vegetablesCategory);
        leafySubcategory.setName("Leafy Greens");
        leafySubcategory.setEnabled(true);
        leafySubcategory = subcategoryRepository.save(leafySubcategory);

        supplier = new Supplier();
        supplier.setName("Himalayan Orchards");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        adminUser = new User();
        adminUser.setFullName("Admin Operator");
        adminUser.setEmail("admin.inv@fresh.in");
        adminUser.setMobile("9876500001");
        adminUser.setPassword("$2a$10$dummyhashedpasswordvalue");
        adminUser.setStatus("ACTIVE");
        adminUser = userRepository.save(adminUser);

        CustomUserDetails adminDetails = new CustomUserDetails(
                adminUser.getId(),
                adminUser.getFullName(),
                adminUser.getEmail(),
                adminUser.getMobile(),
                adminUser.getPassword(),
                "ACTIVE",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(adminDetails, null, adminDetails.getAuthorities()));
    }

    @Test
    void catalogSearchSupportsStemmingVirtualFiltersAndSorting() {
        ProductRequestDTO appleReq = new ProductRequestDTO();
        appleReq.setName("Kashmiri Red Apple");
        appleReq.setCategoryId(fruitsCategory.getId());
        appleReq.setSubcategoryId(applesSubcategory.getId());
        appleReq.setOrganic(true);
        appleReq.setPrice(new BigDecimal("180.00"));
        appleReq.setOriginalPrice(new BigDecimal("220.00"));
        appleReq.setUnit("1 kg");
        appleReq.setStockQuantity(25);
        appleReq.setSupplierId(supplier.getId());
        appleReq.setMarketId(marketHyd.getId());
        productService.createProduct(appleReq);

        ProductRequestDTO spinachReq = new ProductRequestDTO();
        spinachReq.setName("Organic Spinach");
        spinachReq.setCategoryId(vegetablesCategory.getId());
        spinachReq.setSubcategoryId(leafySubcategory.getId());
        spinachReq.setOrganic(true);
        spinachReq.setPrice(new BigDecimal("45.00"));
        spinachReq.setUnit("250 g");
        spinachReq.setStockQuantity(40);
        spinachReq.setSupplierId(supplier.getId());
        spinachReq.setMarketId(marketHyd.getId());
        productService.createProduct(spinachReq);

        PagedResponseDTO<ProductResponseDTO> appleSearch = productService.getCustomerCatalog(
                marketHyd.getId(), "Organic Fruits", null, "apples", "price-asc", 0, 20);
        assertThat(appleSearch.getTotalElements()).isEqualTo(1);
        assertThat(appleSearch.getContent().get(0).getName()).isEqualTo("Kashmiri Red Apple");
        assertThat(appleSearch.getContent().get(0).getDiscountLabel()).isEqualTo("18% OFF");

        PagedResponseDTO<ProductResponseDTO> sortedDesc = productService.getCustomerCatalog(
                marketHyd.getId(), "All Products", null, null, "price-desc", 0, 20);
        assertThat(sortedDesc.getContent()).extracting(ProductResponseDTO::getName)
                .containsExactly("Kashmiri Red Apple", "Organic Spinach");
    }

    @Test
    void createProductRejectsSubcategoryFromWrongCategory() {
        ProductRequestDTO badReq = new ProductRequestDTO();
        badReq.setName("Invalid Apple");
        badReq.setCategoryId(fruitsCategory.getId());
        badReq.setSubcategoryId(leafySubcategory.getId());

        assertThatThrownBy(() -> productService.createProduct(badReq))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void inventoryAdjustmentLogsMovementAndPreventsNegativeStock() {
        ProductRequestDTO productReq = new ProductRequestDTO();
        productReq.setName("Shimla Apple");
        productReq.setCategoryId(fruitsCategory.getId());
        productReq.setPrice(new BigDecimal("150.00"));
        productReq.setUnit("1 kg");
        productReq.setStockQuantity(12);
        productReq.setLowStockThreshold(5);
        productReq.setSupplierId(supplier.getId());
        productReq.setMarketId(marketHyd.getId());

        ProductResponseDTO created = productService.createProduct(productReq);
        Long listingId = created.getVendors().get(0).getId();

        InventoryAdjustmentRequestDTO restockReq = new InventoryAdjustmentRequestDTO();
        restockReq.setVendorListingId(listingId);
        restockReq.setQuantityChanged(8);
        restockReq.setMovementType("RESTOCK");
        restockReq.setReason("Morning hub delivery");

        InventoryMovementResponseDTO restocked = inventoryService.adjustStock(listingId, restockReq);
        assertThat(restocked.getPreviousStock()).isEqualTo(12);
        assertThat(restocked.getNewStock()).isEqualTo(20);
        assertThat(restocked.getChangedByName()).isEqualTo("Admin Operator");

        InventoryAdjustmentRequestDTO invalidDeduct = new InventoryAdjustmentRequestDTO();
        invalidDeduct.setVendorListingId(listingId);
        invalidDeduct.setQuantityChanged(-25);
        invalidDeduct.setReason("Invalid deduction");

        assertThatThrownBy(() -> inventoryService.adjustStock(listingId, invalidDeduct))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        VendorListingResponseDTO duplicateCheckTarget = created.getVendors().get(0);
        VendorListingRequestDTO dupReq = new VendorListingRequestDTO();
        dupReq.setProductId(duplicateCheckTarget.getProductId());
        dupReq.setSupplierId(supplier.getId());
        dupReq.setMarketId(marketHyd.getId());
        dupReq.setPrice(new BigDecimal("160.00"));
        dupReq.setUnit("1 kg");
        dupReq.setStockQuantity(5);

        assertThatThrownBy(() -> vendorListingService.createListing(dupReq))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void customerCatalogComputesRealSoldCountExcludingCancelledAndIncludingCodPendingAndAllMarkets() {
        Market marketBlr = new Market();
        marketBlr.setCode("BLR-S3");
        marketBlr.setName("Bengaluru");
        marketBlr.setLabel("Bengaluru, Karnataka");
        marketBlr.setHubName("Yeshwanthpur Hub");
        marketBlr.setCity("Bengaluru");
        marketBlr.setState("Karnataka");
        marketBlr.setPincode("560022");
        marketBlr.setActive(true);
        marketBlr = marketRepository.save(marketBlr);

        ProductResponseDTO alpha = createCatalogProduct("P3 Alpha Apple", new BigDecimal("100.00"), "4.5", false, false, marketHyd.getId());
        ProductResponseDTO beta = createCatalogProduct("P3 Beta Banana", new BigDecimal("60.00"), "4.2", false, false, marketHyd.getId());
        ProductResponseDTO cancelledOnly = createCatalogProduct("P3 Cancelled Cherry", new BigDecimal("90.00"), "4.0", false, false, marketHyd.getId());
        ProductResponseDTO unsold = createCatalogProduct("P3 Unsold Date", new BigDecimal("80.00"), "4.1", false, false, marketHyd.getId());

        // Add listing for alpha in second market to verify global soldCount across markets
        VendorListingRequestDTO secondMarketListingReq = new VendorListingRequestDTO();
        secondMarketListingReq.setProductId(alpha.getId());
        secondMarketListingReq.setSupplierId(supplier.getId());
        secondMarketListingReq.setMarketId(marketBlr.getId());
        secondMarketListingReq.setPrice(new BigDecimal("105.00"));
        secondMarketListingReq.setUnit("1 kg");
        secondMarketListingReq.setStockQuantity(10);
        VendorListingResponseDTO alphaBlrListing = vendorListingService.createListing(secondMarketListingReq);

        VendorListing alphaHydListing = vendorListingRepository.findById(alpha.getVendors().get(0).getId()).orElseThrow();
        VendorListing alphaBlrEntity = vendorListingRepository.findById(alphaBlrListing.getId()).orElseThrow();
        VendorListing betaListing = vendorListingRepository.findById(beta.getVendors().get(0).getId()).orElseThrow();
        VendorListing cancelledListing = vendorListingRepository.findById(cancelledOnly.getVendors().get(0).getId()).orElseThrow();

        // Alpha: 3 (DELIVERED/PAID in HYD) + 2 (PENDING/COD_PENDING in HYD) + 4 (DELIVERED/PAID in BLR) + 10 (CANCELLED ignored) = 9
        saveOrderWithItem("ORD-P3-1", marketHyd, "DELIVERED", "ONLINE", "PAID", alphaHydListing, 3);
        saveOrderWithItem("ORD-P3-2", marketHyd, "PENDING", "COD", "COD_PENDING", alphaHydListing, 2);
        saveOrderWithItem("ORD-P3-3", marketBlr, "DELIVERED", "ONLINE", "PAID", alphaBlrEntity, 4);
        saveOrderWithItem("ORD-P3-4", marketHyd, "CANCELLED", "COD", "COD_PENDING", alphaHydListing, 10);

        // Beta: 5 (PENDING/COD_PENDING)
        saveOrderWithItem("ORD-P3-5", marketHyd, "PENDING", "COD", "COD_PENDING", betaListing, 5);

        // Cancelled-only product: 7 (CANCELLED) -> 0
        saveOrderWithItem("ORD-P3-6", marketHyd, "CANCELLED", "ONLINE", "REFUNDED", cancelledListing, 7);

        PagedResponseDTO<ProductResponseDTO> catalog = productService.getCustomerCatalog(
                marketHyd.getId(), null, null, null, "bestseller", 0, 20);

        assertThat(catalog.getContent()).extracting(ProductResponseDTO::getId)
                .containsExactly(alpha.getId(), beta.getId(), cancelledOnly.getId(), unsold.getId());
        assertThat(catalog.getContent()).extracting(ProductResponseDTO::getSoldCount)
                .containsExactly(9L, 5L, 0L, 0L);

        // Customer catalog, public product detail, and admin catalog stay aligned
        assertThat(productService.getPublicProductDetail(alpha.getId(), marketHyd.getId()).getSoldCount()).isEqualTo(9L);
        assertThat(productService.getPublicProductDetail(beta.getId(), marketHyd.getId()).getSoldCount()).isEqualTo(5L);
        assertThat(productService.getAdminProducts(null, null, null, marketHyd.getId()))
                .filteredOn(p -> p.getId().equals(unsold.getId()))
                .extracting(ProductResponseDTO::getSoldCount)
                .containsExactly(0L);
    }

    @Test
    void customerCatalogSortingAndPaginationStayDeterministicAcrossAllSortModes() {
        // Note: intentionally give "Best Low" lower soldCount than non-bestsellers so bestSeller flag priority is verified,
        // and create tied soldCount, rating, and price pairs in controlled ID creation order.
        ProductResponseDTO p1BestLowSales = createCatalogProduct("P3 Best Low", new BigDecimal("120.00"), "4.6", true, false, marketHyd.getId());
        ProductResponseDTO p2NonBestHighSales = createCatalogProduct("P3 Popular Top", new BigDecimal("90.00"), "4.8", false, true, marketHyd.getId());
        ProductResponseDTO p3NonBestTiedSalesA = createCatalogProduct("P3 Tied Sales A", new BigDecimal("120.00"), "4.8", false, false, marketHyd.getId());
        ProductResponseDTO p4NonBestTiedSalesB = createCatalogProduct("P3 Tied Sales B", new BigDecimal("90.00"), "4.9", false, true, marketHyd.getId());
        ProductResponseDTO p5BestZeroSales = createCatalogProduct("P3 Best Zero", new BigDecimal("150.00"), "4.6", true, false, marketHyd.getId());

        saveOrderWithItem("ORD-S-1", marketHyd, "DELIVERED", "ONLINE", "PAID",
                vendorListingRepository.findById(p1BestLowSales.getVendors().get(0).getId()).orElseThrow(), 2);
        saveOrderWithItem("ORD-S-2", marketHyd, "DELIVERED", "ONLINE", "PAID",
                vendorListingRepository.findById(p2NonBestHighSales.getVendors().get(0).getId()).orElseThrow(), 10);
        saveOrderWithItem("ORD-S-3", marketHyd, "PENDING", "COD", "COD_PENDING",
                vendorListingRepository.findById(p3NonBestTiedSalesA.getVendors().get(0).getId()).orElseThrow(), 6);
        saveOrderWithItem("ORD-S-4", marketHyd, "DELIVERED", "ONLINE", "PAID",
                vendorListingRepository.findById(p4NonBestTiedSalesB.getVendors().get(0).getId()).orElseThrow(), 6);

        // bestseller: bestSeller=true (p1 sold=2, p5 sold=0) then bestSeller=false (p2 sold=10, p3 sold=6 id<p4, p4 sold=6)
        List<Long> expectedBestsellerIds = List.of(
                p1BestLowSales.getId(),
                p5BestZeroSales.getId(),
                p2NonBestHighSales.getId(),
                p3NonBestTiedSalesA.getId(),
                p4NonBestTiedSalesB.getId());
        assertThat(productService.getCustomerCatalog(marketHyd.getId(), null, null, null, "bestseller", 0, 20).getContent())
                .extracting(ProductResponseDTO::getId)
                .containsExactlyElementsOf(expectedBestsellerIds);

        // popular behaves identically to bestseller
        assertThat(productService.getCustomerCatalog(marketHyd.getId(), null, null, null, "popular", 0, 20).getContent())
                .extracting(ProductResponseDTO::getId)
                .containsExactlyElementsOf(expectedBestsellerIds);

        // rating: rating DESC (4.9, 4.8, 4.8, 4.6, 4.6), ties broken by ID ASC
        assertThat(productService.getCustomerCatalog(marketHyd.getId(), null, null, null, "rating", 0, 20).getContent())
                .extracting(ProductResponseDTO::getId)
                .containsExactly(
                        p4NonBestTiedSalesB.getId(),
                        p2NonBestHighSales.getId(),
                        p3NonBestTiedSalesA.getId(),
                        p1BestLowSales.getId(),
                        p5BestZeroSales.getId());

        // price-asc: 90 (p2, p4), 120 (p1, p3), 150 (p5)
        assertThat(productService.getCustomerCatalog(marketHyd.getId(), null, null, null, "price-asc", 0, 20).getContent())
                .extracting(ProductResponseDTO::getId)
                .containsExactly(
                        p2NonBestHighSales.getId(),
                        p4NonBestTiedSalesB.getId(),
                        p1BestLowSales.getId(),
                        p3NonBestTiedSalesA.getId(),
                        p5BestZeroSales.getId());

        // price-desc: 150 (p5), 120 (p1, p3), 90 (p2, p4)
        assertThat(productService.getCustomerCatalog(marketHyd.getId(), null, null, null, "price-desc", 0, 20).getContent())
                .extracting(ProductResponseDTO::getId)
                .containsExactly(
                        p5BestZeroSales.getId(),
                        p1BestLowSales.getId(),
                        p3NonBestTiedSalesA.getId(),
                        p2NonBestHighSales.getId(),
                        p4NonBestTiedSalesB.getId());

        // featured (default): featured=true (p2, p4) then featured=false (p1, p3, p5), ties by ID ASC
        assertThat(productService.getCustomerCatalog(marketHyd.getId(), null, null, null, "featured", 0, 20).getContent())
                .extracting(ProductResponseDTO::getId)
                .containsExactly(
                        p2NonBestHighSales.getId(),
                        p4NonBestTiedSalesB.getId(),
                        p1BestLowSales.getId(),
                        p3NonBestTiedSalesA.getId(),
                        p5BestZeroSales.getId());

        // Pagination across tied sort keys (size=2) produces exact non-overlapping union
        for (String sortMode : List.of("bestseller", "popular", "rating", "price-asc", "price-desc", "featured")) {
            List<Long> fullIds = productService.getCustomerCatalog(marketHyd.getId(), null, null, null, sortMode, 0, 20)
                    .getContent().stream().map(ProductResponseDTO::getId).toList();

            PagedResponseDTO<ProductResponseDTO> p0 = productService.getCustomerCatalog(marketHyd.getId(), null, null, null, sortMode, 0, 2);
            PagedResponseDTO<ProductResponseDTO> p1 = productService.getCustomerCatalog(marketHyd.getId(), null, null, null, sortMode, 1, 2);
            PagedResponseDTO<ProductResponseDTO> p2Page = productService.getCustomerCatalog(marketHyd.getId(), null, null, null, sortMode, 2, 2);

            List<Long> pagedCombined = new ArrayList<>();
            p0.getContent().forEach(dto -> pagedCombined.add(dto.getId()));
            p1.getContent().forEach(dto -> pagedCombined.add(dto.getId()));
            p2Page.getContent().forEach(dto -> pagedCombined.add(dto.getId()));

            assertThat(pagedCombined).containsExactlyElementsOf(fullIds);
            assertThat(p0.isHasMore()).isTrue();
            assertThat(p1.isHasMore()).isTrue();
            assertThat(p2Page.isHasMore()).isFalse();
        }
    }

    @Test
    void priceDescendingSortKeepsNullPricesLastAndBreaksTiesById() {
        List<ProductResponseDTO> dtos = new ArrayList<>(List.of(
                dtoWith(1L, null, "4.5", false, 0L),
                dtoWith(4L, new BigDecimal("250.00"), "4.5", false, 0L),
                dtoWith(5L, new BigDecimal("120.00"), "4.5", false, 0L),
                dtoWith(2L, new BigDecimal("120.00"), "4.5", false, 0L),
                dtoWith(3L, null, "4.5", false, 0L)));

        productService.sortProducts(dtos, "price-desc");
        assertThat(dtos).extracting(ProductResponseDTO::getId).containsExactly(4L, 2L, 5L, 1L, 3L);

        productService.sortProducts(dtos, "price_asc");
        assertThat(dtos).extracting(ProductResponseDTO::getId).containsExactly(2L, 5L, 4L, 1L, 3L);
    }

    private ProductResponseDTO dtoWith(Long id, BigDecimal price, String rating, boolean bestSeller, long soldCount) {
        ProductResponseDTO dto = new ProductResponseDTO();
        dto.setId(id);
        dto.setPrice(price);
        dto.setRating(rating);
        dto.setBestSeller(bestSeller);
        dto.setFeatured(false);
        dto.setSoldCount(soldCount);
        return dto;
    }

    private ProductResponseDTO createCatalogProduct(
            String name,
            BigDecimal price,
            String rating,
            boolean bestSeller,
            boolean featured,
            Long marketId) {
        ProductRequestDTO req = new ProductRequestDTO();
        req.setName(name);
        req.setCategoryId(fruitsCategory.getId());
        req.setSubcategoryId(applesSubcategory.getId());
        req.setRating(rating);
        req.setBestSeller(bestSeller);
        req.setFeatured(featured);
        req.setPrice(price);
        req.setUnit("1 kg");
        req.setStockQuantity(20);
        req.setSupplierId(supplier.getId());
        req.setMarketId(marketId);
        return productService.createProduct(req);
    }

    private Order saveOrderWithItem(
            String orderNumber,
            Market market,
            String status,
            String paymentMethod,
            String paymentStatus,
            VendorListing listing,
            int quantity) {
        Order order = new Order();
        order.setOrderNumber(orderNumber);
        order.setUser(adminUser);
        order.setMarket(market);
        order.setDeliveryFullName(adminUser.getFullName());
        order.setDeliveryMobileNumber(adminUser.getMobile());
        order.setDeliveryHouseNo("10");
        order.setDeliveryStreetArea("Bowenpally");
        order.setDeliveryCity(market.getCity());
        order.setDeliveryState(market.getState());
        order.setDeliveryPinCode(market.getPincode());
        BigDecimal subtotal = listing.getPrice().multiply(BigDecimal.valueOf(quantity));
        order.setSubtotal(subtotal);
        order.setDeliveryFee(BigDecimal.ZERO);
        order.setDiscountAmount(BigDecimal.ZERO);
        order.setTotalAmount(subtotal);
        order.setStatus(status);
        order.setPaymentMethod(paymentMethod);
        order.setPaymentStatus(paymentStatus);

        OrderItem item = new OrderItem();
        item.setOrder(order);
        item.setVendorListing(listing);
        item.setProductName(listing.getProduct().getName());
        item.setSupplierName(listing.getSupplier().getName());
        item.setUnit(listing.getUnit());
        item.setQuantity(quantity);
        item.setUnitPrice(listing.getPrice());
        item.setSubtotal(subtotal);
        order.getItems().add(item);

        return orderRepository.saveAndFlush(order);
    }
}
