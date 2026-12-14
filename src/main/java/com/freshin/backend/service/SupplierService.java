package com.freshin.backend.service;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.SupplierRequestDTO;
import com.freshin.backend.dto.responseDTO.SupplierResponseDTO;
import com.freshin.backend.entity.Supplier;
import com.freshin.backend.repository.SupplierRepository;
import com.freshin.backend.repository.VendorListingRepository;

@Service
public class SupplierService {

    private final SupplierRepository supplierRepository;
    private final VendorListingRepository vendorListingRepository;

    public SupplierService(
            SupplierRepository supplierRepository,
            VendorListingRepository vendorListingRepository) {
        this.supplierRepository = supplierRepository;
        this.vendorListingRepository = vendorListingRepository;
    }

    @Transactional(readOnly = true)
    public List<SupplierResponseDTO> getActiveSuppliers() {
        return supplierRepository.findByActiveTrueOrderByNameAsc()
                .stream()
                .map(this::toSupplierResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<SupplierResponseDTO> getAllSuppliers() {
        return supplierRepository.findAllByOrderByNameAsc()
                .stream()
                .map(this::toSupplierResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public SupplierResponseDTO getSupplierById(Long id) {
        return toSupplierResponseDTO(findSupplierEntityById(id));
    }

    @Transactional
    public SupplierResponseDTO createSupplier(SupplierRequestDTO request) {
        String normalizedName = request.getName().trim();
        if (supplierRepository.existsByNameIgnoreCase(normalizedName)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Supplier already exists: " + normalizedName);
        }

        Supplier supplier = new Supplier();
        applyRequest(supplier, request, normalizedName);
        return toSupplierResponseDTO(supplierRepository.save(supplier));
    }

    @Transactional
    public SupplierResponseDTO updateSupplier(Long id, SupplierRequestDTO request) {
        Supplier supplier = findSupplierEntityById(id);
        String normalizedName = request.getName().trim();
        if (supplierRepository.existsByNameIgnoreCaseAndIdNot(normalizedName, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Supplier already exists: " + normalizedName);
        }

        applyRequest(supplier, request, normalizedName);
        return toSupplierResponseDTO(supplierRepository.save(supplier));
    }

    @Transactional
    public void deleteSupplier(Long id) {
        Supplier supplier = findSupplierEntityById(id);
        long listingCount = vendorListingRepository.count(
                (root, query, cb) -> cb.equal(root.get("supplier").get("id"), id));
        if (listingCount > 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete supplier with existing vendor listings; deactivate it instead");
        }
        supplierRepository.delete(supplier);
    }

    public Supplier findSupplierEntityById(Long id) {
        return supplierRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier not found"));
    }

    public SupplierResponseDTO toSupplierResponseDTO(Supplier supplier) {
        SupplierResponseDTO dto = new SupplierResponseDTO();
        dto.setId(supplier.getId());
        dto.setName(supplier.getName());
        dto.setContactPerson(supplier.getContactPerson());
        dto.setEmail(supplier.getEmail());
        dto.setPhone(supplier.getPhone());
        dto.setAddress(supplier.getAddress());
        dto.setActive(supplier.getActive());
        dto.setCreatedAt(supplier.getCreatedAt());
        dto.setUpdatedAt(supplier.getUpdatedAt());
        return dto;
    }

    private void applyRequest(Supplier supplier, SupplierRequestDTO request, String normalizedName) {
        supplier.setName(normalizedName);
        supplier.setContactPerson(trimOrNull(request.getContactPerson()));
        supplier.setEmail(trimOrNull(request.getEmail()));
        supplier.setPhone(trimOrNull(request.getPhone()));
        supplier.setAddress(trimOrNull(request.getAddress()));
        supplier.setActive(request.getActive() != null ? request.getActive() : Boolean.TRUE);
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
