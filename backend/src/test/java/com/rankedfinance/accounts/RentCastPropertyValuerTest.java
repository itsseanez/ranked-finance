package com.rankedfinance.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class RentCastPropertyValuerTest {

    private static final String KEY = "rc-key-0123456789abcdef";
    private static final String ADDRESS = "5500 Grand Lake Dr, San Antonio, TX 78244";
    private static final String URL =
            "https://api.rentcast.io/v1/avm/value?address="
                    + "5500%20Grand%20Lake%20Dr%2C%20San%20Antonio%2C%20TX%2078244";

    private MockRestServiceServer server;
    private RentCastPropertyValuer valuer;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        valuer =
                new RentCastPropertyValuer(
                        builder, new RentCastProperties(KEY, "https://api.rentcast.io/v1"));
    }

    @Test
    void mapsTheEstimateAndRange() {
        server.expect(requestTo(URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Api-Key", KEY))
                .andRespond(
                        withSuccess(
                                "{\"price\":420000,\"priceRangeLow\":400000.5,"
                                        + "\"priceRangeHigh\":440000,\"comparables\":[]}",
                                MediaType.APPLICATION_JSON));

        PropertyEstimate estimate = valuer.estimate(ADDRESS).orElseThrow();

        assertThat(estimate.value()).isEqualByComparingTo(new BigDecimal("420000"));
        assertThat(estimate.low()).isEqualByComparingTo(new BigDecimal("400000.50"));
        assertThat(estimate.high()).isEqualByComparingTo(new BigDecimal("440000"));
        server.verify();
    }

    @Test
    void noMatchIsEmpty() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThat(valuer.estimate(ADDRESS)).isEmpty();

        server.reset();
        server.expect(requestTo(URL))
                .andRespond(withSuccess("{\"summary\":\"none\"}", MediaType.APPLICATION_JSON));
        assertThat(valuer.estimate(ADDRESS)).isEmpty();
    }

    @Test
    void serverErrorIsProviderUnavailable() {
        server.expect(requestTo(URL)).andRespond(withServerError());
        assertThatThrownBy(() -> valuer.estimate(ADDRESS))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.PROVIDER_UNAVAILABLE));

        server.reset();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertThatThrownBy(() -> valuer.estimate(ADDRESS))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.PROVIDER_UNAVAILABLE));
    }

    @Test
    void keyAndAddressNeverAppearInTheMessage() {
        server.expect(requestTo(URL)).andRespond(withServerError());
        assertThatThrownBy(() -> valuer.estimate(ADDRESS))
                .satisfies(
                        e -> {
                            assertThat(e.getMessage()).doesNotContain(KEY).doesNotContain("Grand");
                            assertThat(e.getCause()).isNull();
                        });
    }
}
