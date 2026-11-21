package my.help.finance.cian.dto;

import my.help.finance.cian.entity.CianApartment;

import java.util.List;

public record CianParseRs(
        int parsedCount,
        List<CianApartment> apartments,
        String error
) {}