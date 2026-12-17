package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import java.io.File;
import java.util.List;
import java.util.Set;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class ModulePageTest {
    @Rule public final TemporaryFolder files = new TemporaryFolder();

    private static PackageInfo app(String pkg) {
        PackageInfo info = new PackageInfo();
        info.packageName = pkg;
        ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = pkg;
        ai.enabled = true;
        ai.nonLocalizedLabel = pkg;
        info.applicationInfo = ai;
        return info;
    }

    @Test public void listsHeadlessSplitModulesAndRefreshesInstalledPackages() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        ShadowPackageManager packages = Shadow.extract(context.getPackageManager());
        PackageInfo split = app("example.split");
        File apk = files.newFile("split.apk");
        ModuleArchivesTest.writeArchive(apk, "META-INF/xposed/native_init.list");
        split.applicationInfo.splitSourceDirs = new String[]{apk.getPath()};
        packages.installPackage(split);
        packages.installPackage(app("example.ordinary"));
        packages.installPackage(app("example.database"));

        List<ModulePage.Item> first = ModulePage.scan(context, Set.of("example.database"));
        assertTrue(first.stream().anyMatch(it -> it.pkg.equals(split.packageName) && it.desc.contains("应用详情")));
        assertTrue(first.stream().anyMatch(it -> it.pkg.equals("example.database")));
        assertFalse(first.stream().anyMatch(it -> it.pkg.equals("example.ordinary")));

        packages.removePackage(split.packageName);
        PackageInfo legacy = app("example.legacy");
        legacy.applicationInfo.metaData = new Bundle();
        legacy.applicationInfo.metaData.putBoolean("xposedmodule", true);
        packages.installPackage(legacy);
        List<ModulePage.Item> second = ModulePage.scan(context, Set.of("example.database"));
        assertFalse(second.stream().anyMatch(it -> it.pkg.equals(split.packageName)));
        assertTrue(second.stream().anyMatch(it -> it.pkg.equals(legacy.packageName)));
        assertTrue(second.stream().anyMatch(it -> it.pkg.equals("example.database")));
    }

    @Test public void discoversModuleSettingsActivityWithoutMetadata() {
        Application context = RuntimeEnvironment.getApplication();
        ShadowPackageManager packages = Shadow.extract(context.getPackageManager());
        PackageInfo settings = app("example.settings");
        packages.installPackage(settings);
        ResolveInfo match = new ResolveInfo();
        match.activityInfo = new ActivityInfo();
        match.activityInfo.packageName = settings.packageName;
        match.activityInfo.name = "example.settings.Settings";
        match.activityInfo.applicationInfo = settings.applicationInfo;
        match.activityInfo.exported = true;
        match.activityInfo.enabled = true;
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory("de.robv.android.xposed.category.MODULE_SETTINGS");
        packages.addResolveInfoForIntent(intent, match);
        assertTrue(ModulePage.scan(context, Set.of()).stream().anyMatch(it -> it.pkg.equals(settings.packageName)));
    }
}
