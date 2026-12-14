package com.freshin.backend.service;

import java.util.List;
import java.util.Locale;

import jakarta.persistence.EntityManager;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.DeliveryPartnerRequestDTO;
import com.freshin.backend.dto.responseDTO.DeliveryPartnerResponseDTO;
import com.freshin.backend.entity.DeliveryPartner;
import com.freshin.backend.repository.DeliveryPartnerRepository;

@Service
public class DeliveryPartnerService {

    private final DeliveryPartnerRepository deliveryPartnerRepository;
    private final EntityManager entityManager;

    public DeliveryPartnerService(
            DeliveryPartnerRepository deliveryPartnerRepository,
            EntityManager entityManager) {
        this.deliveryPartnerRepository = deliveryPartnerRepository;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public List<DeliveryPartnerResponseDTO> getPartners(String status) {
        List<DeliveryPartner> partners = (status != null && !status.isBlank())
                ? deliveryPartnerRepository.findByStatusOrderByNameAsc(status.trim().toUpperCase(Locale.ROOT))
                : deliveryPartnerRepository.findAllByOrderByNameAsc();
        return partners.stream()
                .map(this::toDeliveryPartnerResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public DeliveryPartnerResponseDTO getPartnerById(Long id) {
        return toDeliveryPartnerResponseDTO(findPartnerEntityById(id));
    }

    @Transactional
    public DeliveryPartnerResponseDTO createPartner(DeliveryPartnerRequestDTO request) {
        String phone = request.getPhone().trim();
        if (deliveryPartnerRepository.existsByPhone(phone)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A delivery partner with this phone number already exists");
        }

        DeliveryPartner partner = new DeliveryPartner();
        applyRequest(partner, request, phone);
        return toDeliveryPartnerResponseDTO(deliveryPartnerRepository.save(partner));
    }

    @Transactional
    public DeliveryPartnerResponseDTO updatePartner(Long id, DeliveryPartnerRequestDTO request) {
        DeliveryPartner partner = findPartnerEntityById(id);
        String phone = request.getPhone().trim();
        if (deliveryPartnerRepository.existsByPhoneAndIdNot(phone, id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Another delivery partner is already registered with this phone number");
        }

        applyRequest(partner, request, phone);
        return toDeliveryPartnerResponseDTO(deliveryPartnerRepository.save(partner));
    }

    @Transactional
    public void deletePartner(Long id) {
        DeliveryPartner partner = findPartnerEntityById(id);
        Long assignedDeliveries = entityManager.createQuery(
                        "SELECT COUNT(od) FROM OrderDelivery od WHERE od.deliveryPartner.id = :partnerId",
                        Long.class)
                .setParameter("partnerId", id)
                .getSingleResult();
        if (assignedDeliveries != null && assignedDeliveries > 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete delivery partner with assigned deliveries; mark partner INACTIVE instead");
        }
        deliveryPartnerRepository.delete(partner);
    }

    public DeliveryPartner findPartnerEntityById(Long id) {
        return deliveryPartnerRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Delivery partner not found"));
    }

    public DeliveryPartnerResponseDTO toDeliveryPartnerResponseDTO(DeliveryPartner partner) {
        DeliveryPartnerResponseDTO dto = new DeliveryPartnerResponseDTO();
        dto.setId(partner.getId());
        dto.setName(partner.getName());
        dto.setPhone(partner.getPhone());
        dto.setEmail(partner.getEmail());
        dto.setVehicleType(partner.getVehicleType());
        dto.setStatus(partner.getStatus());
        dto.setServiceZone(partner.getServiceZone());
        dto.setCreatedAt(partner.getCreatedAt());
        dto.setUpdatedAt(partner.getUpdatedAt());
        return dto;
    }

    private void applyRequest(DeliveryPartner partner, DeliveryPartnerRequestDTO request, String phone) {
        partner.setName(request.getName().trim());
        partner.setPhone(phone);
        partner.setEmail(trimOrNull(request.getEmail()));
        partner.setVehicleType(trimOrNull(request.getVehicleType()));
        partner.setStatus(request.getStatus() != null && !request.getStatus().isBlank()
                ? request.getStatus().trim().toUpperCase(Locale.ROOT)
                : "AVAILABLE");
        partner.setServiceZone(trimOrNull(request.getServiceZone()));
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
