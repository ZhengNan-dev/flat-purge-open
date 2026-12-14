package io.github.etaflat.purge;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Xposed 模块入口：支持 Eta Flat 共存版（io.github.mangi.eta.coexist）与主线版（io.github.mangi.eta）。
 */
public class HookEntry implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !TargetPkg.isSupported(lpparam.packageName)) return;
        try {
            TargetPkg.bindHookPackage(lpparam.packageName);
            XposedBridge.log("[EtaFlatPurge] attach " + lpparam.packageName
                    + " targetSdk=" + (lpparam.appInfo == null ? -1 : lpparam.appInfo.targetSdkVersion));
            PlainHook.apply(lpparam);
        } catch (Throwable t) {
            try { XposedBridge.log("[EtaFlatPurge] entry error: " + t); } catch (Throwable ignored) {}
        }
    }
}
