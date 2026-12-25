package dev.orderbook.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.journal-path=",
        "app.kafka.enabled=false"
})
@AutoConfigureMockMvc
class ExchangeControllerTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void placesAndMatchesOrdersEndToEndViaRest() throws Exception {
        Map<String, Object> sellOrder = Map.of(
                "clientOrderId", "it-sell-1",
                "symbol", "ABC",
                "side", "SELL",
                "type", "LIMIT",
                "price", 10150,
                "quantity", 50
        );
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sellOrder)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accepted").value(true));

        Map<String, Object> buyOrder = Map.of(
                "clientOrderId", "it-buy-1",
                "symbol", "ABC",
                "side", "BUY",
                "type", "LIMIT",
                "price", 10150,
                "quantity", 30
        );
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buyOrder)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accepted").value(true))
                .andExpect(jsonPath("$.tradeCount").value(1));

        mockMvc.perform(get("/api/book/ABC?depth=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bestAsk").value(10150));

        mockMvc.perform(get("/api/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commandsProcessed").isNumber());
    }
}
