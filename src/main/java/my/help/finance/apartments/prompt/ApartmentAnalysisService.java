package my.help.finance.apartments.prompt;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import my.help.finance.avito.entity.Apartment;
import my.help.finance.avito.repository.ApartmentRepository;
import my.help.finance.cian.entity.CianApartment;
import my.help.finance.cian.repository.CianApartmentRepository;
import my.help.finance.common.exception.BusinessValidationException;
import my.help.finance.common.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class ApartmentAnalysisService {
    private static final int MAX_MARKET_LISTINGS = 400;
    private static final double COMPARABLE_AREA_TOLERANCE = 0.25;
    private static final int MAX_COMPARABLES = 20;
    private static final String APARTMENT_FIELD_PREFIX = "apartment.";
    private static final List<String> MARKET_FIELDS = List.of("id", "price", "pricePerMeter", "rooms", "totalArea",
            "floor", "totalFloors", "metroName", "address", "renovation", "yearBuilt", "buildingType");

    private final ApartmentPromptService promptService;
    private final ApartmentRepository avitoRepository;
    private final CianApartmentRepository cianRepository;
    private final ObjectMapper json;

    @Transactional(readOnly = true)
    public String buildPrompt(PromptSource source, PromptMode mode, String listingId, String history) {
        Listing selected = mode == PromptMode.ALL ? null : findListing(source, listingId);
        return promptService.render(source, mode, variables -> resolveValues(source, selected, history, variables));
    }

    private Map<String, String> resolveValues(PromptSource source, Listing selected, String history, Set<String> variables) {
        Map<String, String> values = new HashMap<>();
        if (variables.contains("source")) {
            values.put("source", source.label());
        }
        if (variables.contains("apartments") || variables.contains("apartmentsCount")) {
            var market = listings(source)
                    .filter(listing -> listing.price() != null)
                    .sorted(Comparator.comparing(Listing::price).thenComparing(Listing::id))
                    .limit(MAX_MARKET_LISTINGS)
                    .toList();
            if (variables.contains("apartments")) {
                var data = market.stream().map(listing -> listingData(listing).retain(MARKET_FIELDS)).toList();
                values.put("apartments", json.createArrayNode().addAll(data).toString());
            }
            if (variables.contains("apartmentsCount")) {
                values.put("apartmentsCount", Integer.toString(market.size()));
            }
        }
        if (variables.contains("apartment") || variables.stream().anyMatch(name -> name.startsWith(APARTMENT_FIELD_PREFIX))) {
            var data = listingData(selected);
            if (variables.contains("apartment")) {
                values.put("apartment", data.toString());
            }
            for (String variable : variables) {
                if (variable.startsWith(APARTMENT_FIELD_PREFIX)) {
                    values.put(variable, data.path(variable.substring(APARTMENT_FIELD_PREFIX.length())).asText(""));
                }
            }
        }
        if (variables.contains("comparables")) {
            var comparables = comparables(source, selected).stream().map(this::listingData).toList();
            comparables.forEach(listing -> listing.remove(List.of("description", "registryCheck")));
            values.put("comparables", json.createArrayNode().addAll(comparables).toString());
        }
        if (variables.contains("history")) {
            values.put("history", Objects.toString(history, ""));
        }
        return values;
    }

    private ObjectNode listingData(Listing listing) {
        return json.valueToTree(listing);
    }

    private List<Listing> comparables(PromptSource source, Listing selected) {
        if (selected.rooms() == null || selected.totalArea() == null || selected.totalArea() <= 0) {
            return List.of();
        }

        double areaTolerance = selected.totalArea() * COMPARABLE_AREA_TOLERANCE;
        return listings(source)
                .filter(listing -> !listing.id().equals(selected.id()))
                .filter(listing -> listing.price() != null && listing.price() > 0)
                .filter(listing -> Objects.equals(listing.rooms(), selected.rooms()))
                .filter(listing -> listing.totalArea() != null && listing.totalArea() > 0)
                .filter(listing -> Math.abs(listing.totalArea() - selected.totalArea()) <= areaTolerance)
                .sorted(Comparator.comparingDouble((Listing listing) -> Math.abs(listing.totalArea() - selected.totalArea()))
                        .thenComparing(Listing::id))
                .limit(MAX_COMPARABLES)
                .toList();
    }

    private Listing findListing(PromptSource source, String listingId) {
        if (listingId == null || listingId.isBlank()) {
            throw new BusinessValidationException("Выберите объявление");
        }
        var listing = switch (source) {
            case AVITO -> avitoRepository.findByAvitoId(listingId).map(Listing::fromAvito);
            case CIAN -> cianRepository.findByCianId(listingId).map(Listing::fromCian);
        };
        return listing.orElseThrow(() -> new ResourceNotFoundException("Объявление не найдено"));
    }

    private Stream<Listing> listings(PromptSource source) {
        return switch (source) {
            case AVITO -> avitoRepository.findAll().stream().map(Listing::fromAvito);
            case CIAN -> cianRepository.findAll().stream().map(Listing::fromCian);
        };
    }

    private record Listing(String id, String title, String url, Long price, Long pricePerMeter, String currency,
                           Integer rooms, Double totalArea, Integer floor, Integer totalFloors, String address,
                           String metroName, Integer metroMinutes, String renovation, String buildingType,
                           Integer yearBuilt, Boolean detailVisited,
                           @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDateTime updatedAt,
                           String description, String registryCheck) {
        private static Listing fromAvito(Apartment apartment) {
            return new Listing(apartment.getAvitoId(), apartment.getTitle(), apartment.getUrl(), apartment.getPrice(),
                    apartment.getPricePerMeter(), apartment.getCurrency(), apartment.getRooms(), apartment.getTotalArea(),
                    apartment.getFloor(), apartment.getTotalFloors(), apartment.getAddress(), apartment.getMetroName(),
                    apartment.getMetroMinutes(), apartment.getRenovation(), apartment.getBuildingType(), apartment.getYearBuilt(),
                    apartment.getDetailVisited(), apartment.getUpdatedAt(), apartment.getDescription(), apartment.getRegistryCheck());
        }

        private static Listing fromCian(CianApartment apartment) {
            return new Listing(apartment.getCianId(), apartment.getTitle(), apartment.getUrl(), apartment.getPrice(),
                    apartment.getPricePerMeter(), apartment.getCurrency(), apartment.getRooms(), apartment.getTotalArea(),
                    apartment.getFloor(), apartment.getTotalFloors(), apartment.getAddress(), apartment.getMetroName(),
                    apartment.getMetroMinutes(), apartment.getRenovation(), apartment.getBuildingType(), apartment.getYearBuilt(),
                    apartment.getDetailVisited(), apartment.getUpdatedAt(), apartment.getDescription(), null);
        }
    }
}
