package dev.kamionki.phonon.config;

import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;

/**
 * Serializes simple volume rules as compact floats ("namespace:path": 0.25)
 * and promotes rules with throttling, pitch softening, or anchor tags to JSON objects.
 */
public final class SoundRuleTypeAdapter extends TypeAdapter<SoundRule> {

    @Override
    public void write(JsonWriter out, SoundRule value) throws IOException {
        if (value == null) {
            out.nullValue();
            return;
        }
        if (value.isVolumeOnly()) {
            out.value(round3(value.volume()));
            return;
        }

        out.beginObject();
        out.name("volume").value(round3(value.volume()));
        if (value.cooldownMs() > 0) {
            out.name("cooldownMs").value(value.cooldownMs());
        }
        if (value.maxConcurrent() > 0) {
            out.name("maxConcurrent").value(value.maxConcurrent());
        }
        if (Math.abs(value.minPitch() - SoundRule.MIN_PITCH_BOUND) >= 1e-4f) {
            out.name("minPitch").value(round3(value.minPitch()));
        }
        if (Math.abs(value.maxPitch() - SoundRule.MAX_PITCH_BOUND) >= 1e-4f) {
            out.name("maxPitch").value(round3(value.maxPitch()));
        }
        if (Math.abs(value.pitchShift()) >= 1e-4f) {
            out.name("pitchShift").value(round3(value.pitchShift()));
        }
        if (value.onlyInAnyAnchor()) {
            out.name("onlyInAnyAnchor").value(true);
        }
        out.endObject();
    }

    @Override
    public SoundRule read(JsonReader in) throws IOException {
        JsonToken token = in.peek();
        if (token == JsonToken.NULL) {
            in.nextNull();
            return SoundRule.DEFAULT;
        }
        if (token == JsonToken.NUMBER) {
            float vol = (float) in.nextDouble();
            return SoundRule.ofVolume(vol);
        }
        if (token == JsonToken.BEGIN_OBJECT) {
            float volume = 1.0f;
            int cooldownMs = 0;
            int maxConcurrent = 0;
            float minPitch = SoundRule.MIN_PITCH_BOUND;
            float maxPitch = SoundRule.MAX_PITCH_BOUND;
            float pitchShift = 0.0f;
            boolean onlyInAnyAnchor = false;

            in.beginObject();
            while (in.hasNext()) {
                String name = in.nextName();
                if (in.peek() == JsonToken.NULL) {
                    in.nextNull();
                    continue;
                }
                switch (name) {
                    case "volume" -> volume = (float) in.nextDouble();
                    case "cooldownMs" -> cooldownMs = in.nextInt();
                    case "maxConcurrent" -> maxConcurrent = in.nextInt();
                    case "minPitch" -> minPitch = (float) in.nextDouble();
                    case "maxPitch" -> maxPitch = (float) in.nextDouble();
                    case "pitchShift" -> pitchShift = (float) in.nextDouble();
                    case "onlyInAnyAnchor" -> onlyInAnyAnchor = in.nextBoolean();
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new SoundRule(volume, cooldownMs, maxConcurrent, minPitch, maxPitch, pitchShift, onlyInAnyAnchor);
        }

        in.skipValue();
        return SoundRule.DEFAULT;
    }

    private static double round3(float v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
