package io.github.izakyl.folkways.core.parcel.api;

import io.github.izakyl.folkways.core.front.api.Schema;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** A kind of parcel: its id, the settings it offers and how those settings are saved. */
public interface ParcelRole {

    ResourceLocation id();

    default Schema schema() {
        return Schema.none();
    }

    default ParcelSettingsCodec settingsCodec() {
        return ParcelSettingsCodec.STANDARD;
    }

    default ParcelSettings defaults() {
        return ParcelSettings.byDefault(schema());
    }

    record Defined(ResourceLocation id, Schema schema, ParcelSettingsCodec settingsCodec) implements ParcelRole {
        public Defined {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(schema, "schema");
            Objects.requireNonNull(settingsCodec, "settingsCodec");
        }
    }

    static ParcelRole plain(ResourceLocation id) {
        return new Defined(id, Schema.none(), ParcelSettingsCodec.STANDARD);
    }
}
