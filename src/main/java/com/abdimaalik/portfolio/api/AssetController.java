package com.abdimaalik.portfolio.api;

import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.service.PortfolioService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/assets")
class AssetController {

    private static final Logger log = LoggerFactory.getLogger(AssetController.class);

    private final PortfolioService portfolio;

    AssetController(PortfolioService portfolio) {
        this.portfolio = portfolio;
    }

    record AssetRequest(
            // A slash could never be matched by GET /api/assets/{name}.
            @ValidAssetName @Pattern(regexp = "[^/\\\\]*", message = "must not contain slashes") String name,
            @ValidMoney @PositiveOrZero BigDecimal value,
            @NotNull @DecimalMin("0") @DecimalMax("1") Double risk) {
    }

    @PostMapping
    ResponseEntity<Asset> add(@Valid @RequestBody AssetRequest request) {
        Asset asset = portfolio.addAsset(new Asset(request.name(), request.value(), request.risk()));
        log.info("Asset added: {}", asset.getName());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{name}").buildAndExpand(asset.getName()).encode().toUri();
        return ResponseEntity.created(location).body(asset);
    }

    @GetMapping
    List<Asset> list() {
        return portfolio.getAssets();
    }

    @GetMapping("/{name}")
    Asset get(@PathVariable String name) {
        return portfolio.findAsset(name).orElseThrow(() -> new AssetNotFoundException(name));
    }

    static class AssetNotFoundException extends RuntimeException {
        AssetNotFoundException(String name) {
            super("Asset does not exist: " + name);
        }
    }
}
