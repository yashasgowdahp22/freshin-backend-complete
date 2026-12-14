package com.freshin.backend.service;

import java.util.List;

import jakarta.persistence.EntityManager;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.AddressRequestDTO;
import com.freshin.backend.dto.responseDTO.AddressResponseDTO;
import com.freshin.backend.entity.Address;
import com.freshin.backend.entity.User;
import com.freshin.backend.repository.AddressRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.security.SecurityUtils;

@Service
public class AddressService {

    private final AddressRepository addressRepository;
    private final UserRepository userRepository;
    private final SecurityUtils securityUtils;
    private final EntityManager entityManager;

    public AddressService(
            AddressRepository addressRepository,
            UserRepository userRepository,
            SecurityUtils securityUtils,
            EntityManager entityManager) {
        this.addressRepository = addressRepository;
        this.userRepository = userRepository;
        this.securityUtils = securityUtils;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public List<AddressResponseDTO> getMyAddresses() {
        Long userId = securityUtils.getCurrentUserId();
        return addressRepository.findByUserIdOrderByIsDefaultDescUpdatedAtDesc(userId)
                .stream()
                .map(this::toAddressResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public AddressResponseDTO getMyAddressById(Long addressId) {
        Long userId = securityUtils.getCurrentUserId();
        return toAddressResponseDTO(findOwnedAddress(addressId, userId));
    }

    @Transactional
    public AddressResponseDTO createAddress(AddressRequestDTO request) {
        Long userId = securityUtils.getCurrentUserId();
        boolean isFirstAddress = addressRepository.countByUserId(userId) == 0;
        boolean makeDefault = isFirstAddress || Boolean.TRUE.equals(request.getIsDefault());
        if (makeDefault) {
            addressRepository.clearDefaultForUser(userId);
            entityManager.flush();
            entityManager.clear();
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        Address address = new Address();
        address.setUser(user);
        applyRequest(address, request, makeDefault);
        return toAddressResponseDTO(addressRepository.save(address));
    }

    @Transactional
    public AddressResponseDTO updateAddress(Long addressId, AddressRequestDTO request) {
        Long userId = securityUtils.getCurrentUserId();
        boolean makeDefault = Boolean.TRUE.equals(request.getIsDefault());
        if (makeDefault) {
            addressRepository.clearDefaultForUser(userId);
            entityManager.flush();
            entityManager.clear();
        }

        Address address = findOwnedAddress(addressId, userId);
        boolean wasDefault = Boolean.TRUE.equals(address.getIsDefault());

        applyRequest(address, request, makeDefault);
        Address saved = addressRepository.save(address);

        if (wasDefault && !makeDefault) {
            addressRepository.findFirstByUserIdAndIdNotOrderByUpdatedAtDesc(userId, saved.getId())
                    .ifPresent(replacement -> {
                        replacement.setIsDefault(Boolean.TRUE);
                        addressRepository.save(replacement);
                    });
        }

        return toAddressResponseDTO(saved);
    }

    @Transactional
    public AddressResponseDTO setDefaultAddress(Long addressId) {
        Long userId = securityUtils.getCurrentUserId();
        findOwnedAddress(addressId, userId);
        addressRepository.clearDefaultForUser(userId);
        entityManager.flush();
        entityManager.clear();
        Address address = findOwnedAddress(addressId, userId);
        address.setIsDefault(Boolean.TRUE);
        return toAddressResponseDTO(addressRepository.save(address));
    }

    @Transactional
    public void deleteAddress(Long addressId) {
        Long userId = securityUtils.getCurrentUserId();
        Address address = findOwnedAddress(addressId, userId);
        boolean wasDefault = Boolean.TRUE.equals(address.getIsDefault());

        entityManager.createQuery("UPDATE Order o SET o.deliveryAddress = null WHERE o.deliveryAddress.id = :addressId")
                .setParameter("addressId", addressId)
                .executeUpdate();

        addressRepository.delete(address);

        if (wasDefault) {
            addressRepository.findFirstByUserIdAndIdNotOrderByUpdatedAtDesc(userId, addressId)
                    .ifPresent(replacement -> {
                        replacement.setIsDefault(Boolean.TRUE);
                        addressRepository.save(replacement);
                    });
        }
    }

    public Address findOwnedAddress(Long addressId, Long userId) {
        return addressRepository.findByIdAndUserId(addressId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Address not found"));
    }

    public AddressResponseDTO toAddressResponseDTO(Address address) {
        AddressResponseDTO dto = new AddressResponseDTO();
        dto.setId(address.getId());
        dto.setFullName(address.getFullName());
        dto.setMobileNumber(address.getMobileNumber());
        dto.setHouseNo(address.getHouseNo());
        dto.setStreetArea(address.getStreetArea());
        dto.setCity(address.getCity());
        dto.setState(address.getState());
        dto.setPinCode(address.getPinCode());
        dto.setInstructions(address.getInstructions());
        dto.setLabel(address.getLabel());
        dto.setIsDefault(address.getIsDefault());
        dto.setCreatedAt(address.getCreatedAt());
        dto.setUpdatedAt(address.getUpdatedAt());
        return dto;
    }

    private void applyRequest(Address address, AddressRequestDTO request, boolean makeDefault) {
        address.setFullName(request.getFullName().trim());
        address.setMobileNumber(request.getMobileNumber().trim());
        address.setHouseNo(request.getHouseNo().trim());
        address.setStreetArea(request.getStreetArea().trim());
        address.setCity(request.getCity().trim());
        address.setState(request.getState().trim());
        address.setPinCode(request.getPinCode().trim());
        address.setInstructions(trimOrNull(request.getInstructions()));
        address.setLabel(hasText(request.getLabel()) ? request.getLabel().trim() : "Home");
        address.setIsDefault(makeDefault);
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
