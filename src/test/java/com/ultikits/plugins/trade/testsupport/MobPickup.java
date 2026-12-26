package com.ultikits.plugins.trade.testsupport;

import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import static net.bytebuddy.matcher.ElementMatchers.named;

/**
 * Gives the dropped items of the test server {@code setCanMobPickup} and {@code canMobPickup}, which MockBukkit does not
 * implement: it throws, and the module would take that for a drop with an unknown result. JUnit finds this extension by
 * {@code junit-platform.properties}, so it applies to every test class.
 */
public final class MobPickup implements BeforeAllCallback {
    /** Public because the code below runs inside MockBukkit's class. */
    public static final Set<Object> REFUSED = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static boolean installed;

    @Override
    public void beforeAll(ExtensionContext context) {
        install();
    }

    /** Changes the bodies only: the coverage agent has added a method to the class, which must stay. */
    private static synchronized void install() {
        if (installed) {
            return;
        }
        new AgentBuilder.Default().disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .type(named("org.mockbukkit.mockbukkit.entity.ItemMock"))
                .transform((type, description, loader, module, domain) -> type
                        .visit(Advice.to(Setter.class).on(named("setCanMobPickup")))
                        .visit(Advice.to(Getter.class).on(named("canMobPickup"))))
                .installOn(ByteBuddyAgent.install());
        installed = true;
    }

    public static final class Setter {
        private Setter() {
        }

        /** The value returned here skips the method itself. */
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static boolean set(@Advice.This Object item, @Advice.Argument(0) boolean allowed) {
            if (allowed) {
                REFUSED.remove(item);
            } else {
                REFUSED.add(item);
            }
            return true;
        }
    }

    public static final class Getter {
        private Getter() {
        }

        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static boolean skip() {
            return true;
        }

        @Advice.OnMethodExit
        public static void get(@Advice.This Object item, @Advice.Return(readOnly = false) boolean allowed) {
            allowed = !REFUSED.contains(item);
        }
    }
}
