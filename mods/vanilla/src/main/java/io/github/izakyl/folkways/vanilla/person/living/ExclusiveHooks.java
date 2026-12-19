package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.assignment.api.ExclusiveBinding;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import java.util.Optional;

/**
 * Consumption side of the optional M26/W41 Exclusive hook. It only reads the resident-side
 * {@link ExclusiveBinding} from W57 and has no effect when the binding is absent or the settings are off. It never
 * changes work selection, never adds a social penalty by default and never touches facility-side admission.
 */
final class ExclusiveHooks {

    private ExclusiveHooks() {
    }

    /** Whether the resident is bound exclusively to the facility of the work they are doing right now. */
    static boolean boundAtWork(LivingPresence living, ResidentEntity person) {
        Optional<ExclusiveBinding> binding = living.exclusiveBinding(person.id());
        if (binding.isEmpty()) {
            return false;
        }
        return person.activeWork().flatMap(work -> work.facility())
            .filter(binding.get().facility()::equals).isPresent();
    }

    /** Optional focus work-speed factor, or 1.0 when disabled or the resident is not doing the bound facility. */
    static double focusFactor(LivingPresence living, ResidentEntity person, ExclusiveHookSettings settings) {
        if (!settings.focusEnabled() || settings.focusWorkSpeed() <= 1.0D) {
            return 1.0D;
        }
        return boundAtWork(living, person) ? settings.focusWorkSpeed() : 1.0D;
    }

    /** Optional isolation mood source, or 0 when disabled, unbound or the resident has chatted recently enough. */
    static int isolation(LivingPresence living, ResidentEntity person, long now, ExclusiveHookSettings settings) {
        if (!settings.isolationEnabled() || settings.isolationMood() >= 0) {
            return 0;
        }
        if (!boundAtWork(living, person)) {
            return 0;
        }
        long lastChat = living.mood(person.id()).since(Mood.Kind.CHATTED);
        return now - lastChat > settings.isolationThresholdTicks() ? settings.isolationMood() : 0;
    }
}
