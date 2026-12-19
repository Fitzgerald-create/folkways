package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.effect.Modifier;
import io.github.izakyl.folkways.core.effect.Scope;
import io.github.izakyl.folkways.core.effect.Stats;
import io.github.izakyl.folkways.core.front.api.read.Residents;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import io.github.izakyl.folkways.vanilla.person.trait.Traits;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

final class Relationships {
    enum Interaction { CHITCHAT, DEEP_TALK, SLIGHT }

    static Residents.Relationship read(LivingPresence living, ServerLevel level, UUID first, UUID second) {
        long now = level.getGameTime();
        SocialSettings settings = SocialSettings.current();
        var memories = living.mood(first).about(second, now);
        int opinion = memories.stream().filter(memory -> countsForAffinity(memory, settings))
            .mapToInt(memory -> memory.opinion(now)).sum();
        var reasons = new ArrayList<Residents.Reason>();
        memories.stream().filter(memory -> memory.opinion(now) != 0 && countsForAffinity(memory, settings))
            .collect(java.util.stream.Collectors.groupingBy(Mood.Memory::kind,
                java.util.stream.Collectors.summingInt(memory -> memory.opinion(now))))
            .forEach((kind, amount) -> reasons.add(new Residents.Reason(kind.id, amount)));
        String housing = living.sharedRoom(level, first, second);
        int room = housing.equals("cramped") ? -8 : housing.equals("goodRoom") ? 6 : 0;
        if (room != 0) {
            reasons.add(new Residents.Reason(housing, room));
        }
        opinion += room;
        String family = "";
        if (level.getEntity(first) instanceof ResidentEntity person) {
            var relation = person.family().get(second);
            if (relation != null) {
                family = relation.name().toLowerCase(java.util.Locale.ROOT);
                opinion += 25;
                reasons.add(new Residents.Reason(family, 25));
            }
        }
        opinion = Math.clamp(opinion, -100, 100);
        boolean sustained = memories.stream().filter(memory -> now - memory.start() >= Mood.DAY)
            .filter(memory -> countsForAffinity(memory, settings))
            .mapToInt(memory -> memory.opinion(now)).sum() + room + (family.isEmpty() ? 0 : 25)
            >= settings.companionThreshold();
        String label = opinion >= settings.companionThreshold() && sustained ? "companion"
            : opinion >= settings.friendThreshold() ? "friend"
            : opinion <= -settings.rivalThreshold() ? "rival" : "neutral";
        reasons.sort(Comparator.comparingInt((Residents.Reason reason) -> Math.abs(reason.amount())).reversed()
            .thenComparing(Residents.Reason::key));
        var experiences = memories.stream().map(memory ->
            new Residents.SocialMemory(memory.kind().id, memory.amount(), Math.max(0, now - memory.start()))).toList();
        return new Residents.Relationship(second, opinion, label, family, housing, reasons, experiences);
    }

    // Under the separated model only social facts feed affinity; shared work feeds the familiarity axis instead.
    private static boolean countsForAffinity(Mood.Memory memory, SocialSettings settings) {
        return settings.workedTogetherCountsAsAffinity() || memory.kind() != Mood.Kind.WORKED_TOGETHER;
    }

    /** Derived familiarity axis: only shared-work evidence, never stored separately. */
    static int familiarity(Mood mood, UUID about, long now) {
        return mood.about(about, now).stream().filter(memory -> memory.kind() == Mood.Kind.WORKED_TOGETHER)
            .mapToInt(memory -> memory.opinion(now)).sum();
    }

    /** Derived friction axis: recent negative interactions, decaying by the configured window. */
    static int friction(Mood mood, UUID about, long now, long windowTicks) {
        return mood.about(about, now).stream()
            .filter(memory -> (memory.kind() == Mood.Kind.SLIGHT || memory.kind() == Mood.Kind.ARGUMENT)
                && now - memory.start() <= windowTicks)
            .mapToInt(memory -> Math.max(0, -memory.amount())).sum();
    }

    /** Additional derived tags for a relationship; original labels are kept unchanged. */
    static List<String> tags(Mood mood, UUID about, int opinion, long now) {
        SocialSettings settings = SocialSettings.current();
        List<String> tags = new ArrayList<>();
        boolean rival = opinion <= -settings.rivalThreshold();
        if (settings.familiarityEnabled() && !rival
                && familiarity(mood, about, now) >= settings.familiarityThreshold()) {
            tags.add("partner");
        }
        if (settings.frictionEnabled() && friction(mood, about, now, settings.frictionWindowTicks())
                >= settings.frictionThreshold()) {
            tags.add("friction");
        }
        return List.copyOf(tags);
    }

    static Interaction choose(LivingPresence living, ServerLevel level, ResidentEntity first, ResidentEntity second) {
        int opinion = living.relationship(level, first.id(), second.id()).opinion();
        double affinity = Math.clamp(Traits.compatibility(level.registryAccess(), first.id(), first.traits(),
            second.id(), second.traits()) + opinion, -100, 100);
        double chat = 5;
        double deep = Math.max(0.5, 2 + affinity / 20) * first.traitWeight("deep_talk");
        double slight = Math.max(0.25, 1 - affinity / 25) * first.traitWeight("slight");
        double roll = level.random.nextDouble() * (chat + deep + slight);
        return roll < chat ? Interaction.CHITCHAT : roll < chat + deep ? Interaction.DEEP_TALK : Interaction.SLIGHT;
    }

    static void interact(LivingPresence living, ServerLevel level, UUID first, UUID second, Interaction kind) {
        long now = level.getGameTime();
        Mood a = living.assignMood(first);
        Mood b = living.assignMood(second);
        switch (kind) {
            case CHITCHAT -> {
                a.remember(Mood.Kind.CHITCHAT, second, 5, now);
                b.remember(Mood.Kind.CHITCHAT, first, 5, now);
            }
            case DEEP_TALK -> {
                a.remember(Mood.Kind.DEEP_TALK, second, 12, now);
                b.remember(Mood.Kind.DEEP_TALK, first, 12, now);
            }
            case SLIGHT -> {
                boolean argument = living.relationship(level, second, first).opinion()
                    <= -SocialSettings.current().rivalThreshold();
                a.remember(Mood.Kind.SLIGHT, second, -8, now);
                b.remember(Mood.Kind.SLIGHT, first, -20, now);
                if (argument) {
                    a.remember(Mood.Kind.ARGUMENT, second, -5, now);
                    b.remember(Mood.Kind.ARGUMENT, first, -5, now);
                }
            }
        }
        living.changed();
    }

    static List<Effects.Part> parts(LivingPresence living, ServerLevel level, ResidentEntity person) {
        var trade = person.activeTrade();
        if (trade.isEmpty()) {
            return List.of();
        }
        SocialSettings settings = SocialSettings.current();
        long now = level.getGameTime();
        var work = person.activeWork();
        boolean friend = false, familiar = false, rival = false, friction = false, mentor = false;
        for (ResidentEntity peer : level.getEntitiesOfClass(ResidentEntity.class, person.getBoundingBox().inflate(6),
                other -> other != person && other.isAlive() && other.colonyId().equals(person.colonyId())
                    && other.activeTrade().equals(trade))) {
            int opinion = living.relationship(level, person.id(), peer.id()).opinion();
            // Social work modifiers only bear on the work both residents are doing right now.
            if (work.isPresent() && work.equals(peer.activeWork())) {
                friend |= settings.friendEnabled() && opinion >= settings.friendThreshold();
                rival |= settings.rivalEnabled() && opinion <= -settings.rivalThreshold();
                if (settings.familiarityEnabled() && opinion > -settings.rivalThreshold()) {
                    familiar |= familiarity(living.mood(person.id()), peer.id(), now)
                        >= settings.familiarityThreshold();
                }
                if (settings.frictionEnabled()) {
                    friction |= friction(living.mood(person.id()), peer.id(), now,
                        settings.frictionWindowTicks()) >= settings.frictionThreshold();
                }
            }
            mentor |= settings.mentorEnabled() && person.perks().level(trade.get()) <= 2
                && peer.perks().level(trade.get()) >= 5;
        }
        List<Effects.Part> parts = new ArrayList<>();
        // At most one positive and one negative modifier; the strongest positive wins without stacking.
        String positiveSource = null;
        double positiveFactor = 1.0D;
        if (friend && settings.friendWorkSpeed() != 1.0D) {
            positiveSource = "social/friend";
            positiveFactor = settings.friendWorkSpeed();
        } else if (familiar && settings.familiarityWorkSpeed() != 1.0D) {
            positiveSource = "social/familiarity";
            positiveFactor = settings.familiarityWorkSpeed();
        }
        ExclusiveHookSettings hook = ExclusiveHookSettings.current();
        if (hook.focusEnabled() && hook.focusWorkSpeed() > 1.0D && hook.focusWorkSpeed() > positiveFactor
                && ExclusiveHooks.boundAtWork(living, person)) {
            positiveSource = "social/exclusive";
            positiveFactor = hook.focusWorkSpeed();
        }
        if (positiveSource != null) {
            parts.add(new Effects.Part(positiveSource, new Modifier.Multiply(Stats.WORK_SPEED,
                positiveFactor, Scope.trade(trade.get()))));
        }
        if (rival && settings.rivalWorkSpeed() != 1.0D) {
            parts.add(new Effects.Part("social/rival", new Modifier.Multiply(Stats.WORK_SPEED,
                settings.rivalWorkSpeed(), Scope.trade(trade.get()))));
        } else if (friction && settings.frictionWorkSpeed() != 1.0D) {
            parts.add(new Effects.Part("social/friction", new Modifier.Multiply(Stats.WORK_SPEED,
                settings.frictionWorkSpeed(), Scope.trade(trade.get()))));
        }
        if (mentor && settings.mentorProficiency() != 1.0D) {
            parts.add(new Effects.Part("social/mentor", new Modifier.Multiply(Stats.PROFICIENCY,
                settings.mentorProficiency(), Scope.trade(trade.get()))));
        }
        return parts;
    }
}
