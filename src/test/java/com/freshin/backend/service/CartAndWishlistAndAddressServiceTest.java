package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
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

import com.freshin.backend.dto.requestDTO.AddressRequestDTO;
import com.freshin.backend.dto.requestDTO.CartItemRequestDTO;
import com.freshin.backend.dto.requestDTO.CartItemUpdateRequestDTO;
import com.freshin.backend.dto.requestDTO.WishlistRequestDTO;
import com.freshin.backend.dto.responseDTO.AddressResponseDTO;
import com.freshin.backend.dto.responseDTO.CartResponseDTO;
import com.freshin.backend.dto.responseDTO.WishlistResponseDTO;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Product;
import com.freshin.backend.entity.Supplier;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.SupplierRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.VendorListingRepository;
import com.freshin.backend.security.CustomUserDetails;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CartAndWishlistAndAddressServiceTest {

    @Autowired
    private CartService cartService;
    @Autowired
    private AddressService addressService;
    @Autowired
    private WishlistService wishlistService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private MarketRepository marketRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private SupplierRepository supplierRepository;
    @Autowired
    private VendorListingRepository vendorListingRepository;

    private User customer1;
    private User customer2;
    private VendorListing hydListing;
    private VendorListing blrListing;
    private Product appleProduct;

    @BeforeEach
    void setUp() {
        Market marketHyd = new Market();
        marketHyd.setCode("HYD");
        marketHyd.setName("Hyderabad");
        marketHyd.setLabel("Hyderabad, Telangana");
        marketHyd.setHubName("Bowenpally Hub");
        marketHyd.setCity("Hyderabad");
        marketHyd.setState("Telangana");
        marketHyd.setPincode("500009");
        marketHyd.setActive(true);
        marketHyd = marketRepository.save(marketHyd);

        Market marketBlr = new Market();
        marketBlr.setCode("BLR");
        marketBlr.setName("Bengaluru");
        marketBlr.setLabel("Bengaluru, Karnataka");
        marketBlr.setHubName("KR Market Hub");
        marketBlr.setCity("Bengaluru");
        marketBlr.setState("Karnataka");
        marketBlr.setPincode("560002");
        marketBlr.setActive(true);
        marketBlr = marketRepository.save(marketBlr);

        customer1 = new User();
        customer1.setFullName("Rohan Verma");
        customer1.setEmail("rohan@fresh.in");
        customer1.setMobile("9876543201");
        customer1.setPassword("$2a$10$dummyhash");
        customer1.setPreferredMarket(marketHyd);
        customer1.setStatus("ACTIVE");
        customer1 = userRepository.save(customer1);

        customer2 = new User();
        customer2.setFullName("Meera Nair");
        customer2.setEmail("meera@fresh.in");
        customer2.setMobile("9876543202");
        customer2.setPassword("$2a$10$dummyhash");
        customer2.setPreferredMarket(marketHyd);
        customer2.setStatus("ACTIVE");
        customer2 = userRepository.save(customer2);

        Category fruits = new Category();
        fruits.setName("Fruits");
        fruits.setEnabled(true);
        fruits = categoryRepository.save(fruits);

        appleProduct = new Product();
        appleProduct.setName("Honeycrisp Apple");
        appleProduct.setCategory(fruits);
        appleProduct.setOrganic(true);
        appleProduct.setActive(true);
        appleProduct = productRepository.save(appleProduct);

        Supplier supplier = new Supplier();
        supplier.setName("Valley Farms");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        hydListing = new VendorListing();
        hydListing.setProduct(appleProduct);
        hydListing.setSupplier(supplier);
        hydListing.setMarket(marketHyd);
        hydListing.setPrice(new BigDecimal("120.00"));
        hydListing.setOriginalPrice(new BigDecimal("150.00"));
        hydListing.setUnit("1 kg");
        hydListing.setStockQuantity(5);
        hydListing.setAvailable(true);
        hydListing = vendorListingRepository.save(hydListing);

        blrListing = new VendorListing();
        blrListing.setProduct(appleProduct);
        blrListing.setSupplier(supplier);
        blrListing.setMarket(marketBlr);
        blrListing.setPrice(new BigDecimal("135.00"));
        blrListing.setUnit("1 kg");
        blrListing.setStockQuantity(10);
        blrListing.setAvailable(true);
        blrListing = vendorListingRepository.save(blrListing);

        authenticateAs(customer1);
    }

    @Test
    void cartEnforcesSingleMarketConsistencyStockLimitAndServerTotals() {
        CartItemRequestDTO addHyd = new CartItemRequestDTO();
        addHyd.setVendorListingId(hydListing.getId());
        addHyd.setQuantity(2);

        CartResponseDTO cart = cartService.addItem(addHyd);
        assertThat(cart.getTotalItems()).isEqualTo(2);
        assertThat(cart.getSubtotal()).isEqualByComparingTo("240.00");
        assertThat(cart.getTotalSavings()).isEqualByComparingTo("60.00");
        assertThat(cart.getMarketCode()).isEqualTo("HYD");

        CartItemRequestDTO crossMarket = new CartItemRequestDTO();
        crossMarket.setVendorListingId(blrListing.getId());
        crossMarket.setQuantity(1);

        assertThatThrownBy(() -> cartService.addItem(crossMarket))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        CartItemUpdateRequestDTO exceedStock = new CartItemUpdateRequestDTO();
        exceedStock.setQuantity(6);
        Long itemId = cart.getItems().get(0).getId();

        assertThatThrownBy(() -> cartService.updateItemQuantity(itemId, exceedStock))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void addressManagesDefaultsAtomicallyAndProtectsOwnership() {
        AddressRequestDTO first = buildAddress("Rohan Verma", false);
        AddressResponseDTO savedFirst = addressService.createAddress(first);
        assertThat(savedFirst.getIsDefault()).isTrue();

        AddressRequestDTO second = buildAddress("Rohan Office", true);
        AddressResponseDTO savedSecond = addressService.createAddress(second);
        assertThat(savedSecond.getIsDefault()).isTrue();
        assertThat(addressService.getMyAddressById(savedFirst.getId()).getIsDefault()).isFalse();

        addressService.deleteAddress(savedSecond.getId());
        List<AddressResponseDTO> remaining = addressService.getMyAddresses();
        assertThat(remaining).hasSize(1);
        assertThat(remaining.get(0).getIsDefault()).isTrue();

        authenticateAs(customer2);
        assertThatThrownBy(() -> addressService.getMyAddressById(savedFirst.getId()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void wishlistAddIsIdempotentAndRemoveClearsEntry() {
        WishlistRequestDTO req = new WishlistRequestDTO();
        req.setProductId(appleProduct.getId());

        WishlistResponseDTO firstAdd = wishlistService.addToWishlist(req);
        WishlistResponseDTO secondAdd = wishlistService.addToWishlist(req);
        assertThat(secondAdd.getId()).isEqualTo(firstAdd.getId());
        assertThat(wishlistService.isInWishlist(appleProduct.getId())).isTrue();

        wishlistService.removeFromWishlist(appleProduct.getId());
        assertThat(wishlistService.isInWishlist(appleProduct.getId())).isFalse();
    }

    private AddressRequestDTO buildAddress(String fullName, boolean isDefault) {
        AddressRequestDTO dto = new AddressRequestDTO();
        dto.setFullName(fullName);
        dto.setMobileNumber("9876543210");
        dto.setHouseNo("12-B");
        dto.setStreetArea("Banjara Hills");
        dto.setCity("Hyderabad");
        dto.setState("Telangana");
        dto.setPinCode("500034");
        dto.setLabel("Home");
        dto.setIsDefault(isDefault);
        return dto;
    }

    private void authenticateAs(User user) {
        CustomUserDetails details = new CustomUserDetails(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getMobile(),
                user.getPassword(),
                "ACTIVE",
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }
}
