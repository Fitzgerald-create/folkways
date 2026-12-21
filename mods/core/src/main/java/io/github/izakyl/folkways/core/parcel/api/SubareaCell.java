package io.github.izakyl.folkways.core.parcel.api;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * One cell of a unified subarea. The block keeps its height for held zones and its face for district surfaces, so a
 * cliff, ceiling or slope is never flattened into a bare column.
 */
public record SubareaCell(BlockPos block, Optional<Direction> face) implements Comparable<SubareaCell> {

    public SubareaCell {
        if (block == null) {
            throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "a subarea cell names no block");
        }
        block = block.immutable();
        face = face == null ? Optional.empty() : face;
    }

    public static SubareaCell of(BlockPos block) {
        return new SubareaCell(block, Optional.empty());
    }

    public static SubareaCell of(BlockPos block, Direction face) {
        return new SubareaCell(block, Optional.of(face));
    }

    public static SubareaCell of(BlockPos block, Optional<Direction> face) {
        return new SubareaCell(block, face);
    }

    public boolean hasFace() {
        return face.isPresent();
    }

    @Override
    public int compareTo(SubareaCell other) {
        int order = block.compareTo(other.block);
        if (order != 0) {
            return order;
        }
        return Integer.compare(face.map(Direction::get3DDataValue).orElse(-1),
            other.face.map(Direction::get3DDataValue).orElse(-1));
    }
}
