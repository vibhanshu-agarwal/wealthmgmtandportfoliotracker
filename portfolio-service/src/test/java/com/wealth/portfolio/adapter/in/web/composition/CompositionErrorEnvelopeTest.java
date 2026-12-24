package com.wealth.portfolio.adapter.in.web.composition;

import com.wealth.portfolio.application.port.in.GetPortfolioVersion;
import com.wealth.catalog.UnsupportedAssetException;
import com.wealth.portfolio.adapter.in.web.GlobalExceptionHandler;
import com.wealth.portfolio.domain.composition.ContractErrorCode;
import com.wealth.portfolio.domain.composition.DuplicateTickerException;
import com.wealth.portfolio.domain.composition.LifecycleNotPermittedException;
import com.wealth.portfolio.domain.composition.PortfolioVersionConflictException;
import com.wealth.portfolio.domain.composition.QuantityOutOfDomainException;
import com.wealth.portfolio.domain.composition.UnsupportedAssetsException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CompositionErrorEnvelopeTest {

    @Mock
    GetPortfolioVersion portfolioVersion;

    @Test
    void versionConflictMapsTo409WithCurrentVersion() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(portfolioVersion);

        ResponseEntity<ContractError> response =
                handler.handlePortfolioVersionConflict(new PortfolioVersionConflictException(7L));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody())
                .isNotNull()
                .satisfies(body -> {
                    assertThat(body.error()).isEqualTo(ContractErrorCode.portfolio_version_conflict);
                    assertThat(body.currentVersion()).isEqualTo(7L);
                });
    }

    @Test
    void uniquenessRaceConflictReReadsCurrentVersionByUserId() {
        String userId = "user-race";
        when(portfolioVersion.byUserId(userId)).thenReturn(3L);
        GlobalExceptionHandler handler = new GlobalExceptionHandler(portfolioVersion);

        ResponseEntity<ContractError> response =
                handler.handlePortfolioVersionConflict(
                        PortfolioVersionConflictException.unresolvedForUser(userId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().currentVersion()).isEqualTo(3L);
        assertThat(response.getBody().error()).isEqualTo(ContractErrorCode.portfolio_version_conflict);
    }

    @Test
    void failedCasConflictReReadsCurrentVersionByPortfolioId() {
        UUID portfolioId = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        when(portfolioVersion.byPortfolioId(portfolioId)).thenReturn(11L);
        GlobalExceptionHandler handler = new GlobalExceptionHandler(portfolioVersion);

        ResponseEntity<ContractError> response =
                handler.handlePortfolioVersionConflict(
                        PortfolioVersionConflictException.unresolvedForPortfolio(portfolioId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().currentVersion()).isEqualTo(11L);
    }

    @Test
    void quantityOutOfDomainMapsTo400WithTickers() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(portfolioVersion);
        ResponseEntity<ContractError> response =
                handler.handleQuantityOutOfDomain(
                        new QuantityOutOfDomainException(List.of("AAPL", "MSFT")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody())
                .isNotNull()
                .satisfies(body -> {
                    assertThat(body.error()).isEqualTo(ContractErrorCode.quantity_out_of_domain);
                    assertThat(body.tickers()).containsExactly("AAPL", "MSFT");
                });
    }

    @Test
    void duplicateTickerMapsTo400WithTickers() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(portfolioVersion);
        ResponseEntity<ContractError> response =
                handler.handleDuplicateTicker(new DuplicateTickerException(List.of("AAPL")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().error()).isEqualTo(ContractErrorCode.duplicate_ticker);
        assertThat(response.getBody().tickers()).containsExactly("AAPL");
    }

    @Test
    void pluralUnsupportedAssetsMapsTo422WithTickerAndOrderedTickers() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(portfolioVersion);
        ResponseEntity<ContractError> response =
                handler.handleUnsupportedAssets(
                        new UnsupportedAssetsException(List.of("FOO", "BAR"), "cat-v1"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody())
                .isNotNull()
                .satisfies(body -> {
                    assertThat(body.error()).isEqualTo(ContractErrorCode.unsupported_asset);
                    assertThat(body.catalogVersion()).isEqualTo("cat-v1");
                    assertThat(body.ticker()).isEqualTo("FOO");
                    assertThat(body.tickers()).containsExactly("FOO", "BAR");
                });
    }

    @Test
    void lifecycleNotPermittedMapsTo422WithTickerAndTickers() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(portfolioVersion);
        ResponseEntity<ContractError> response =
                handler.handleLifecycleNotPermitted(
                        new LifecycleNotPermittedException(List.of("TATAMOTORS.NS"), "cat-v1"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody())
                .isNotNull()
                .satisfies(body -> {
                    assertThat(body.error()).isEqualTo(ContractErrorCode.lifecycle_not_permitted);
                    assertThat(body.ticker()).isEqualTo("TATAMOTORS.NS");
                    assertThat(body.tickers()).containsExactly("TATAMOTORS.NS");
                    assertThat(body.catalogVersion()).isEqualTo("cat-v1");
                });
    }

    @Test
    void singularSpecAUnsupportedAssetBodyPreservedByteForByte() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(portfolioVersion);
        UnsupportedAssetException ex = new UnsupportedAssetException("FAKE", "c3dcb95e4e09212a");

        ResponseEntity<Map<String, Object>> response = handler.handleUnsupportedAsset(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody())
                .containsOnlyKeys("error", "ticker", "catalogVersion")
                .containsEntry("error", "unsupported_asset")
                .containsEntry("ticker", "FAKE")
                .containsEntry("catalogVersion", "c3dcb95e4e09212a");
    }
}
