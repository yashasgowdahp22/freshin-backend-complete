package com.freshin.backend.service;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.MarketRequestDTO;
import com.freshin.backend.dto.responseDTO.MarketResponseDTO;
import com.freshin.backend.entity.Market;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.VendorListingRepository;

@Service
public class MarketService {

    private final MarketRepository marketRepository;
    private final VendorListingRepository vendorListingRepository;

    public MarketService(
            MarketRepository marketRepository,
            VendorListingRepository vendorListingRepository) {
        this.marketRepository = marketRepository;
        this.vendorListingRepository = vendorListingRepository;
    }

    @Transactional(readOnly = true)
    public List<MarketResponseDTO> getActiveMarkets() {
        return marketRepository.findByActiveTrueOrderByIdAsc()
                .stream()
                .map(this::toMarketResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MarketResponseDTO> getAllMarkets() {
        return marketRepository.findAllByOrderByIdAsc()
                .stream()
                .map(this::toMarketResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public MarketResponseDTO getMarketById(Long id) {
        return toMarketResponseDTO(findMarketEntityById(id));
    }

    @Transactional
    public MarketResponseDTO createMarket(MarketRequestDTO request) {
        String normalizedCode = normalizeCode(request.getCode());
        if (marketRepository.existsByCodeIgnoreCase(normalizedCode)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Market code already exists: " + normalizedCode);
        }

        Market market = new Market();
        applyRequest(market, request, normalizedCode);
        return toMarketResponseDTO(marketRepository.save(market));
    }

    @Transactional
    public MarketResponseDTO updateMarket(Long id, MarketRequestDTO request) {
        Market market = findMarketEntityById(id);
        String normalizedCode = normalizeCode(request.getCode());
        if (marketRepository.existsByCodeIgnoreCaseAndIdNot(normalizedCode, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Market code already exists: " + normalizedCode);
        }

        applyRequest(market, request, normalizedCode);
        return toMarketResponseDTO(marketRepository.save(market));
    }

    @Transactional
    public void deleteMarket(Long id) {
        Market market = findMarketEntityById(id);
        long listingCount = vendorListingRepository.count(
                (root, query, cb) -> cb.equal(root.get("market").get("id"), id));
        if (listingCount > 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete market with existing vendor listings; deactivate it instead");
        }
        marketRepository.delete(market);
    }

    public Market findMarketEntityById(Long id) {
        return marketRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Market not found"));
    }

    public MarketResponseDTO toMarketResponseDTO(Market market) {
        MarketResponseDTO dto = new MarketResponseDTO();
        dto.setId(market.getId());
        dto.setCode(market.getCode());
        dto.setName(market.getName());
        dto.setLabel(market.getLabel());
        dto.setHubName(market.getHubName());
        dto.setCity(market.getCity());
        dto.setState(market.getState());
        dto.setPincode(market.getPincode());
        dto.setActive(market.getActive());
        dto.setHub(market.getHub());
        dto.setCreatedAt(market.getCreatedAt());
        dto.setUpdatedAt(market.getUpdatedAt());
        return dto;
    }

    private void applyRequest(Market market, MarketRequestDTO request, String normalizedCode) {
        String name = request.getName().trim();
        String city = request.getCity().trim();
        String state = request.getState().trim();
        String label = hasText(request.getLabel()) ? request.getLabel().trim() : name + ", " + state;
        String hubName = hasText(request.getHubName()) ? request.getHubName().trim() : name + " Hub";

        market.setCode(normalizedCode);
        market.setName(name);
        market.setLabel(label);
        market.setHubName(hubName);
        market.setCity(city);
        market.setState(state);
        market.setPincode(request.getPincode().trim());
        market.setActive(request.getActive() != null ? request.getActive() : Boolean.TRUE);
        market.setHub(request.getHub() != null ? request.getHub() : Boolean.FALSE);
    }

    private String normalizeCode(String code) {
        return code == null ? "" : code.trim().toUpperCase();
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
