package io.droidme.maestrogateway.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CommandRegistryTest {

    private final CommandRegistry registry = new CommandRegistry();

    @Test
    void looksUpCommandsCaseInsensitively() {
        assertThat(registry.find("power")).hasValueSatisfying(command ->
                assertThat(command.maestroId()).isEqualTo(34));
        assertThat(registry.find("POWER_LEVEL")).hasValueSatisfying(command ->
                assertThat(command.maestroId()).isEqualTo(36));
    }

    @Test
    void keepsTheBasicFanCommandWhenTheDiagnosticsOneHasTheSameName() {
        assertThat(registry.find("DuctedFan1")).hasValueSatisfying(command -> {
            assertThat(command.maestroId()).isEqualTo(38);
            assertThat(command.category()).isEqualTo(CommandCategory.BASIC);
        });
    }

    @Test
    void exposesDiagnosticsFanCommandsUnderPrefixedAliases() {
        assertThat(registry.find("Diagnostics_DuctedFan1")).hasValueSatisfying(command -> {
            assertThat(command.maestroId()).isEqualTo(6);
            assertThat(command.type()).isEqualTo(CommandType.PERCENTAGE);
            assertThat(command.category()).isEqualTo(CommandCategory.DIAGNOSTICS);
        });
    }

    @Test
    void supportsAlternativeSpellings() {
        assertThat(registry.find("Celcius_Fahrenheit")).hasValueSatisfying(command ->
                assertThat(command.maestroId()).isEqualTo(49));
        assertThat(registry.find("3WayValve")).hasValueSatisfying(command ->
                assertThat(command.maestroId()).isEqualTo(9));
    }

    @Test
    void returnsEmptyForUnknownOrBlankNames() {
        assertThat(registry.find("NoSuchCommand")).isEmpty();
        assertThat(registry.find("")).isEmpty();
        assertThat(registry.find(null)).isEmpty();
    }

    @Test
    void registersWifiProbesAndExtraParametersCommand() {
        assertThat(registry.find("WifiSonde_Temperature1")).hasValueSatisfying(command -> {
            assertThat(command.maestroId()).isEqualTo(51);
            assertThat(command.type()).isEqualTo(CommandType.WIFI_PROBE);
        });
        assertThat(registry.find("wifisonde_temperature2")).hasValueSatisfying(command ->
                assertThat(command.maestroId()).isEqualTo(52));
        assertThat(registry.find("WifiSonde_Temperature3")).hasValueSatisfying(command ->
                assertThat(command.maestroId()).isEqualTo(53));
        assertThat(registry.find("GetExtraParameters")).hasValueSatisfying(command -> {
            assertThat(command.maestroId()).isEqualTo(11);
            assertThat(command.type()).isEqualTo(CommandType.GET_EXTRA_PARAMETERS);
        });
        assertThat(registry.find("Room_Input")).hasValueSatisfying(command -> {
            assertThat(command.maestroId()).isEqualTo(356);
            assertThat(command.type()).isEqualTo(CommandType.WRITE_DATABASE_BYTE);
        });
    }
}
