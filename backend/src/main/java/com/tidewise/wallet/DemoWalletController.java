package com.tidewise.wallet;

import com.tidewise.common.ApiException;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.common.TideWiseProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Demo console helpers for the TideWise Voice prototype (docs/VOICE.md): pick a sample user or agent.
 * Refuses unless tidewise.demo.enabled=true, like the SMS outbox. Never returns a PIN or PIN hash.
 */
@RestController
public class DemoWalletController {

    private final WalletService wallets;
    private final PinGuard pins;
    private final boolean enabled;

    public DemoWalletController(WalletService wallets, PinGuard pins, TideWiseProperties props) {
        this.wallets = wallets;
        this.pins = pins;
        this.enabled = props.demo() != null && props.demo().enabled();
    }

    @GetMapping("/api/demo/wallets")
    public List<WalletService.WalletView> wallets() {
        requireDemo();
        return wallets.all();
    }

    @GetMapping("/api/demo/agents")
    public List<WalletService.AgentView> agents() {
        requireDemo();
        return wallets.agents();
    }

    /** Clears a PIN lock between rehearsals, so a practice run with wrong PINs can't lock the stage demo. */
    @PostMapping("/api/demo/wallets/{phone}/unlock")
    public Map<String, Object> unlock(@PathVariable String phone) {
        requireDemo();
        wallets.find(phone).orElseThrow(() -> ApiException.notFound("No TideWise wallet for this number."));
        pins.unlock(PhoneNumbers.normalize(phone));
        return Map.of("ok", true);
    }

    private void requireDemo() {
        if (!enabled) throw ApiException.notFound("Not found");
    }
}
