package my.help.finance;

import org.springframework.stereotype.Controller;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class PageController {
    @Value("${navigation.home-url}")
    private String homeUrl;

    @GetMapping("/home")
    public String home() {
        return "redirect:" + homeUrl;
    }


    @GetMapping("/")
    public String index() {
        return "redirect:/page/finance";
    }

    @GetMapping("/page/finance")
    public String financePage() {
        return "finance/finance";
    }

    @GetMapping("/page/analysis")
    public String analysisPage() {
        return "finance/analysis";
    }

    @GetMapping("/page/runway")
    public String runwayPage() {
        return "finance/runway";
    }

    @GetMapping("/page/asset-sandbox")
    public String assetSandboxPage() {
        return "finance/asset-sandbox";
    }

    @GetMapping("/page/invest")
    public String investPage() {
        return "finance/invest";
    }

    @GetMapping("/page/ofz")
    public String ofzPage() {
        return "finance/ofz";
    }

    @GetMapping("/page/deposits")
    public String depositsPage() {
        return "finance/deposits";
    }

    @GetMapping("/page/apartments")
    public String apartmentsPage() { return "finance/apartments"; }

    @GetMapping("/page/cian")
    public String cianPage() { return "finance/cian"; }

    @GetMapping("/page/cian/analysis")
    public String cianAnalysisPage() { return "finance/cian-analysis"; }

    @GetMapping("/page/avito")
    public String avitoPage() {
        return "finance/avito";
    }

    @GetMapping("/page/key/rate")
    public String keyratePage() {
        return "finance/keyrate";
    }

    @GetMapping("/page/currency/rate")
    public String currencyRatePage() {
        return "finance/currencyrate";
    }

}
