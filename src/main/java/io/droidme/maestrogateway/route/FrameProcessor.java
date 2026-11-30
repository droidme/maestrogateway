package io.droidme.maestrogateway.route;

import io.droidme.maestrogateway.protocol.InfoFrameParser;
import java.util.Map;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.springframework.stereotype.Component;

/** Parses a raw information frame into a map. An unparsable frame becomes a {@code null} body. */
@Component
public class FrameProcessor implements Processor {

    private final InfoFrameParser parser;

    public FrameProcessor(InfoFrameParser parser) {
        this.parser = parser;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void process(Exchange exchange) {
        Object body = exchange.getIn().getBody();
        if (body instanceof Map<?, ?> map) {
            exchange.getIn().setBody(map.isEmpty() ? null : (Map<String, Object>) map);
            return;
        }
        String frame = exchange.getIn().getBody(String.class);
        Map<String, Object> parsed = parser.parse(frame);
        exchange.getIn().setBody(parsed.isEmpty() ? null : parsed);
    }
}
