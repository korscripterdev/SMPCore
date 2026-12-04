package team.korscripterdev.smpcore.lifecycle;

import team.korscripterdev.smpcore.core.SMPCore;

/**
 * Applies validated config.yml values to the running services.
 */
public final class CoreBootstrap {

    private CoreBootstrap() {
    }

    public static void applySettings(SMPCore core, CoreSettings settings) {
        core.messages().apply(core.messages().store(), settings.defaultLocale(), settings.forcedLocale(),
                settings.detectClientLocale(), settings.styles());
        core.audit().configure(settings.logCategories(), settings.zone());
        core.dialogs().callbackLifetime(settings.dialogCallbackLifetime());
        core.performanceMode(settings.performanceMode());
        core.interactions().apply(settings.interactive());
    }
}
