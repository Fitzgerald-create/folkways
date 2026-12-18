package io.github.izakyl.folkways.core.machine.api;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * A kind of work an external machine can complete on a parcel: tilling, planting, harvesting, felling, mining and
 * hauling. M15 only names the work; whether the work happens and what it yields stay with the external machine and the
 * facility output, so no machine interface ever produces items by itself.
 */
public record MachineWork(ResourceLocation id) {

    public static final MachineWork TILL = of("folkways_core:till");
    public static final MachineWork PLANT = of("folkways_core:plant");
    public static final MachineWork HARVEST = of("folkways_core:harvest");
    public static final MachineWork FELL = of("folkways_core:fell");
    public static final MachineWork MINE = of("folkways_core:mine");
    public static final MachineWork HAUL = of("folkways_core:haul");

    public MachineWork {
        Objects.requireNonNull(id, "id");
    }

    public static MachineWork of(String id) {
        return new MachineWork(ResourceLocation.parse(Objects.requireNonNull(id, "id")));
    }

    public static MachineWork of(ResourceLocation id) {
        return new MachineWork(id);
    }

    /** The translation key a player-facing name of this work uses. */
    public String translationKey() {
        return "folkways.machine.work." + id.getNamespace() + "." + id.getPath();
    }
}
