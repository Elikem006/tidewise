package com.tidewise.voice;

/**
 * Makes her phone actually ring. In browser mode (the stage demo) there is nothing to do: the browser phone polls
 * {@code /api/demo/phones/{phone}/incoming}. In Africa's Talking mode it places an outbound call; when she answers,
 * AT calls our webhook and the call continues there.
 */
@FunctionalInterface
public interface VoiceDialer {
    void dial(String phoneE164);
}
