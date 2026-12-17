package io.github.izakyl.folkways.core.parcel.api;

import io.github.izakyl.folkways.core.facility.api.control.Value;
import net.minecraft.nbt.CompoundTag;

/** Turns a parcel's settings into saved data and back. A role may supply its own codec. */
public interface ParcelSettingsCodec {

    CompoundTag encode(ParcelSettings settings);

    ParcelSettings decode(CompoundTag tag);

    /** Facility values keyed by setting name; the same shape the book's facility settings already use. */
    ParcelSettingsCodec STANDARD = new ParcelSettingsCodec() {
        @Override
        public CompoundTag encode(ParcelSettings settings) {
            return Value.saveAll(settings.parameters());
        }

        @Override
        public ParcelSettings decode(CompoundTag tag) {
            return ParcelSettings.ofParameters(Value.loadAll(tag));
        }
    };

    static ParcelSettingsCodec standard() {
        return STANDARD;
    }
}
