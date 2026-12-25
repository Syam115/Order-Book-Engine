package dev.orderbook.server;

import dev.orderbook.engine.matching.EngineRuntime;
import dev.orderbook.engine.model.BookSnapshot;
import dev.orderbook.engine.model.CancelOrder;
import dev.orderbook.engine.model.ModifyOrder;
import dev.orderbook.engine.model.NewOrder;
import dev.orderbook.engine.model.OpenOrderView;
import dev.orderbook.engine.model.OrderType;
import dev.orderbook.engine.model.RejectReason;
import dev.orderbook.engine.model.Side;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api")
public class ExchangeController {
    private final ExchangeService service;

    public ExchangeController(ExchangeService service) {
        this.service = service;
    }

    public record PlaceOrderRequest(
            String clientOrderId,
            String symbol,
            Side side,
            OrderType type,
            long price,
            long quantity) {
    }

    public record ModifyOrderRequest(
            String symbol,
            long price,
            long quantity) {
    }

    @GetMapping("/symbols")
    public Set<String> symbols() {
        return service.symbols();
    }

    @PostMapping("/orders")
    public ResponseEntity<EngineRuntime.CommandOutcome> placeOrder(@RequestBody PlaceOrderRequest req) throws Exception {
        String sym = req.symbol() == null ? null : req.symbol().toUpperCase();
        NewOrder cmd = new NewOrder(req.clientOrderId(), sym, req.side(), req.type(), req.price(), req.quantity());
        EngineRuntime.CommandOutcome outcome = service.submit(cmd).get(5, TimeUnit.SECONDS);
        if (outcome.accepted()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(outcome);
        }
        return ResponseEntity.status(mapRejectStatus(outcome.rejectReason())).body(outcome);
    }

    @DeleteMapping("/orders/{id}")
    public ResponseEntity<EngineRuntime.CommandOutcome> cancelOrder(
            @PathVariable("id") long orderId,
            @RequestParam(value = "symbol", required = false) String symbol) throws Exception {
        String sym = symbol == null ? null : symbol.toUpperCase();
        EngineRuntime.CommandOutcome outcome = service.submit(new CancelOrder(sym, orderId)).get(5, TimeUnit.SECONDS);
        if (outcome.accepted()) {
            return ResponseEntity.ok(outcome);
        }
        return ResponseEntity.status(mapRejectStatus(outcome.rejectReason())).body(outcome);
    }

    @PatchMapping("/orders/{id}")
    public ResponseEntity<EngineRuntime.CommandOutcome> modifyOrder(
            @PathVariable("id") long orderId,
            @RequestBody ModifyOrderRequest req) throws Exception {
        String sym = req.symbol() == null ? null : req.symbol().toUpperCase();
        EngineRuntime.CommandOutcome outcome = service.submit(new ModifyOrder(sym, orderId, req.price(), req.quantity())).get(5, TimeUnit.SECONDS);
        if (outcome.accepted()) {
            return ResponseEntity.ok(outcome);
        }
        return ResponseEntity.status(mapRejectStatus(outcome.rejectReason())).body(outcome);
    }

    @GetMapping("/orders")
    public List<OpenOrderView> openOrders(@RequestParam("symbol") String symbol) {
        return service.openOrders(symbol);
    }

    @GetMapping("/book/{symbol}")
    public ResponseEntity<BookSnapshot> book(
            @PathVariable("symbol") String symbol,
            @RequestParam(value = "depth", defaultValue = "10") int depth) {
        BookSnapshot snap = service.book(symbol, Math.max(1, Math.min(depth, 50)));
        if (snap == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(snap);
    }

    @GetMapping("/trades/{symbol}")
    public List<ExchangeService.TradeView> trades(
            @PathVariable("symbol") String symbol,
            @RequestParam(value = "limit", defaultValue = "50") int limit) {
        return service.recentTrades(symbol, Math.max(1, Math.min(limit, 200)));
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return service.stats();
    }

    @PostMapping("/simulate")
    public ResponseEntity<Map<String, Object>> simulate(
            @RequestParam(value = "symbol", defaultValue = "ABC") String symbol,
            @RequestParam(value = "count", defaultValue = "15") int count) {
        int submitted = service.simulateMarket(symbol, count);
        if (submitted < 0) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("error", "Rate limited: wait 400ms between simulations"));
        }
        return ResponseEntity.ok(Map.of("submitted", submitted, "symbol", symbol.toUpperCase()));
    }

    private static HttpStatus mapRejectStatus(RejectReason reason) {
        if (reason == null) return HttpStatus.BAD_REQUEST;
        return switch (reason) {
            case QUEUE_FULL -> HttpStatus.SERVICE_UNAVAILABLE;
            case UNKNOWN_ORDER -> HttpStatus.NOT_FOUND;
            case DUPLICATE_CLIENT_ORDER_ID -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_REQUEST;
        };
    }
}
