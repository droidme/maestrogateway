package io.droidme.maestrogateway.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.droidme.maestrogateway.TestProperties;
import io.droidme.maestrogateway.metrics.MaestroMetrics;
import io.droidme.maestrogateway.protocol.CommandDefinition;
import io.droidme.maestrogateway.protocol.CommandEncoder;
import io.droidme.maestrogateway.protocol.CommandRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MaestroWebSocketClientTest {

    private final List<String> receivedFrames = new ArrayList<>();
    private final List<Map<String, Object>> receivedFields = new ArrayList<>();
    private final CommandRegistry registry = new CommandRegistry();
    private MaestroWebSocketClient client;

    @BeforeEach
    void setUp() {
        FrameSink sink = new FrameSink() {
            @Override
            public void accept(String frame) {
                receivedFrames.add(frame);
            }

            @Override
            public void acceptFields(Map<String, Object> fields) {
                receivedFields.add(fields);
            }
        };
        client = new MaestroWebSocketClient(
                TestProperties.defaults(),
                sink,
                mock(ConnectionListener.class),
                new CommandQueue(),
                new CommandEncoder(),
                registry,
                new MaestroMetrics(new SimpleMeterRegistry()));
    }

    @Test
    void enforcesRoomInputGuardOnlyForWifiProbeCommands() {
        CommandDefinition probe = registry.find("WifiSonde_Temperature1").orElseThrow();
        CommandDefinition power = registry.find("Power").orElseThrow();

        // Unknown at startup does not block probe transmissions.
        assertThat(client.canSendCommand(probe)).isTrue();

        client.handleFrame("03|02|03|01|012c|01");
        assertThat(client.canSendCommand(probe)).isFalse();
        assertThat(client.canSendCommand(power)).isTrue();

        client.handleFrame("03|02|03|ff|012c|01");
        assertThat(client.canSendCommand(probe)).isTrue();
        assertThat(receivedFrames).containsExactly("03|02|03|01|012c|01", "03|02|03|ff|012c|01");
    }

    @Test
    void handlesProbeIntervalRepliesAcrossInterleavedInfoFrames() {
        CommandDefinition probe = registry.find("WifiSonde_Temperature1").orElseThrow();
        client.recordPendingProbe(probe);

        client.handleFrame("01%7C0B|06^");
        client.handleFrame("0f^");
        // A second stray 2-hex frame without pending probe is ignored.
        client.handleFrame("14");

        assertThat(receivedFrames).containsExactly("01|0B|06");
        assertThat(receivedFields).containsExactly(Map.of("WifiSondeInterval1", 15));
    }
}
