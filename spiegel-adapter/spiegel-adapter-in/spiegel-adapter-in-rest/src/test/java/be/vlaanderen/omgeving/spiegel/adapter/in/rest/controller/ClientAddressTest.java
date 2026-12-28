package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** How clients are told apart (feature 002, FR-6). */
class ClientAddressTest {

  @ParameterizedTest
  @CsvSource({
    "192.0.2.1, 192.0.2.1",
    "192.0.2.1:50123, 192.0.2.1",
    "::ffff:192.0.2.1, 192.0.2.1",
    "::ffff:c000:201, 192.0.2.1",
    "2001:db8:1:2:3:4:5:6, 20010db800010002/64",
    "2001:DB8:1:2::9, 20010db800010002/64",
    "[2001:db8:1:2::9]:50123, 20010db800010002/64",
    "[2001:db8:1:2::9], 20010db800010002/64",
    "2001:db8:1:3::9, 20010db800010003/64",
    "fe80::1%no-such-interface, fe80000000000000/64",
    "0:0:0:0:0:0:0:1, 0000000000000000/64",
  })
  @DisplayName("AC-5.5, AC-5.6 the address of a client, or its IPv6 /64 network")
  void readsAddress(String address, String client) {
    assertThat(ClientAddress.of(address)).isEqualTo(client);
  }

  @ParameterizedTest
  @CsvSource({"unknown", "client.example.org", "192.0.2.1.5", "g::1", "1:2:3", "''", "_hidden"})
  @DisplayName("What is no address is one client, and no name is looked up")
  void joinsWhatIsNoAddress(String address) {
    assertThat(ClientAddress.of(address)).isEqualTo("unknown");
  }
}
