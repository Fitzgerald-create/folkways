package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.output.api.OutputSource;
import io.github.izakyl.folkways.core.quality.api.QualityFeedRule;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.resident.api.WorkGesture;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

abstract class PenNode implements Node {

    record Chore(UUID id, Quarry beast, Runnable worked, PastDay made, Optional<UUID> facility) {

        Chore {
            facility = facility == null ? Optional.empty() : facility;
        }

        Chore(UUID id, Quarry beast, Runnable worked, PastDay made) {
            this(id, beast, worked, made, Optional.empty());
        }
    }

    private final NodeSpec spec;
    private final UUID subject;
    private final Runnable worked;
    private final PastDay made;
    private final Optional<UUID> facility;
    private final double feedFactor;
    private final QualityFeedRule qualityRule;

    PenNode(NodeSpec spec, UUID subject, PastDay made) {
        this(spec, subject, () -> { }, made, Optional.empty(), 1.0D, QualityFeedRule.inactive());
    }

    PenNode(NodeSpec spec, UUID subject, PastDay made, Optional<UUID> facility) {
        this(spec, subject, () -> { }, made, facility, 1.0D, QualityFeedRule.inactive());
    }

    PenNode(NodeSpec spec, Chore chore) {
        this(spec, chore, 1.0D);
    }

    PenNode(NodeSpec spec, Chore chore, double feedFactor) {
        this(spec, chore, feedFactor, QualityFeedRule.inactive());
    }

    PenNode(NodeSpec spec, Chore chore, double feedFactor, QualityFeedRule qualityRule) {
        this(spec, chore.beast().subject(), chore.worked(), chore.made(), chore.facility(), feedFactor, qualityRule);
    }

    PenNode(NodeSpec spec, UUID subject, PastDay made, Optional<UUID> facility, double feedFactor) {
        this(spec, subject, () -> { }, made, facility, feedFactor, QualityFeedRule.inactive());
    }

    PenNode(NodeSpec spec, UUID subject, PastDay made, Optional<UUID> facility, double feedFactor,
            QualityFeedRule qualityRule) {
        this(spec, subject, () -> { }, made, facility, feedFactor, qualityRule);
    }

    private PenNode(NodeSpec spec, UUID subject, Runnable worked, PastDay made, Optional<UUID> facility,
            double feedFactor, QualityFeedRule qualityRule) {
        this.spec = spec;
        this.subject = subject;
        this.worked = worked;
        this.made = made;
        this.facility = facility == null ? Optional.empty() : facility;
        this.feedFactor = Double.isFinite(feedFactor) ? Math.clamp(feedFactor, 0.0D, 1.0D) : 0.0D;
        this.qualityRule = qualityRule == null ? QualityFeedRule.inactive() : qualityRule;
    }

    static NodeSpec.Builder declare(Chore chore, Herd.Job job) {
        NodeSpec.Builder builder = NodeSpec.of(chore.id(), PastureContent.ID, chore.beast().at(),
                chore.beast().stances(), Workload.Once.of(job.laborTicks(), PastureContent::haste))
            .vocation(PastureContent.trade())
            .gesture(WorkGesture.SWING)
            .focus(chore.beast().at().cell());
        chore.facility().ifPresent(builder::facility);
        return builder;
    }

    @Override
    public final NodeSpec spec() {
        return spec;
    }

    @Override
    public void ended(ServerLevel level, Ending how) {
        if (how instanceof Ending.Done) {
            worked.run();
        }
    }

    final UUID subject() {
        return subject;
    }

    // What the work made goes on the pasture's own count.
    // The pasture's main output is settled through M21 before it goes back to the core, keeping its entries and
    // counts.
    final List<ItemStack> mainOutput(ServerLevel level, OutputSource source, List<ItemStack> produced) {
        return FacilityOutputs.settle(level, source, facility, spec.site().cell(), spec.doing(), produced,
            feedFactor, qualityRule);
    }

    final Outcome counted(ServerLevel level, Outcome outcome) {
        made.record(spec, outcome, level.getGameTime());
        return outcome;
    }

    final Outcome refuse(PastureRefusal why) {
        return Outcome.failed(why);
    }
}
