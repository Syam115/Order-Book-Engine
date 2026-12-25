package dev.orderbook.engine.matching;

import dev.orderbook.engine.model.CancelOrder;
import dev.orderbook.engine.model.ModifyOrder;
import dev.orderbook.engine.model.NewOrder;

public interface MatchingEngine {
    void submit(NewOrder command, EventSink out);

    void cancel(CancelOrder command, EventSink out);

    void modify(ModifyOrder command, EventSink out);
}
