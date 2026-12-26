package com.ultikits.plugins.trade.testsupport;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.dynamic.loading.ClassReloadingStrategy;
import net.bytebuddy.implementation.MethodDelegation;
import net.bytebuddy.implementation.bind.annotation.Argument;
import net.bytebuddy.implementation.bind.annotation.This;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.mockbukkit.mockbukkit.entity.ItemMock;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import static net.bytebuddy.matcher.ElementMatchers.named;

/**
 * Gives the dropped items of the test server {@code setCanMobPickup} and {@code canMobPickup}, which MockBukkit does not
 * implement: it throws, and the module would take that for a drop with an unknown result. JUnit finds this extension by
 * {@code junit-platform.properties}, so it applies to every test class.
 */
public final class MobPickup implements BeforeAllCallback {
    private static final Map<Object, Boolean> REFUSED = Collections.synchronizedMap(new WeakHashMap<>());
    private static boolean installed;

    @Override
    public void beforeAll(ExtensionContext context) {
        install();
    }

    private static synchronized void install() {
        if (installed) {
            return;
        }
        ByteBuddyAgent.install();
        new ByteBuddy().redefine(ItemMock.class)
                .method(named("setCanMobPickup")).intercept(MethodDelegation.to(Setter.class))
                .method(named("canMobPickup")).intercept(MethodDelegation.to(Getter.class))
                .make().load(ItemMock.class.getClassLoader(), ClassReloadingStrategy.fromInstalledAgent());
        installed = true;
    }

    public static final class Setter {
        private Setter() {
        }

        public static void set(@This Object item, @Argument(0) boolean allowed) {
            REFUSED.put(item, !allowed);
        }
    }

    public static final class Getter {
        private Getter() {
        }

        public static boolean get(@This Object item) {
            return !REFUSED.getOrDefault(item, false);
        }
    }
}
