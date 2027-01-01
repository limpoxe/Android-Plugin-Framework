package com.limpoxe.fairy.manager.mapping;

import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
import static com.limpoxe.fairy.manager.mapping.PluginStubBinding.buildDefaultAction;

import android.app.Application;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.os.Build;

import com.limpoxe.fairy.content.PluginActivityInfo;
import com.limpoxe.fairy.content.PluginDescriptor;
import com.limpoxe.fairy.core.FairyGlobal;
import com.limpoxe.fairy.core.PluginCreator;
import com.limpoxe.fairy.util.LogUtil;
import com.limpoxe.fairy.util.ResourceUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class StubActivityMappingProcessor implements StubMappingProcessor {

    /**
     * key:stub Activity Name
     * value:plugin Activity Name
     */
    private static HashMap<String, List<String>> singleTaskActivityMapping = new HashMap<String, List<String>>();
    private static HashMap<String, List<String>> singleTopActivityMapping = new HashMap<String, List<String>>();
    private static HashMap<String, List<String>> singleInstanceActivityMapping = new HashMap<String, List<String>>();
    private static HashMap<String, List<String>> standardActivityMapping = new HashMap<String, List<String>>();
    private static HashMap<String, List<String>> standardActivityTranslucentMapping = new HashMap<String, List<String>>();

    private static String standardLandspaceActivity = null;

    private static boolean isPoolInited = false;

    public static void prepareTranslucentStubs(PluginDescriptor descriptor) {
        Application host = FairyGlobal.getHostApplication();
        prepareTranslucentStubs(descriptor, host, host.getResources(), configurationKey(host));
    }

    private static String configurationKey(Application host) {
        return Build.FINGERPRINT + '|' + host.getApplicationInfo().sourceDir + '|'
                + host.getResources().getConfiguration();
    }

    private static boolean needsTranslucentStub(PluginDescriptor descriptor, String activityName) {
        Application host = FairyGlobal.getHostApplication();
        String key = configurationKey(host);
        Boolean cached = descriptor.requiresTranslucentStub(activityName, key);
        if (cached == null) {
            prepareTranslucentStubs(descriptor, host, host.getResources(), key);
            cached = descriptor.requiresTranslucentStub(activityName, key);
        }
        return Boolean.TRUE.equals(cached);
    }

    private static void prepareTranslucentStubs(PluginDescriptor descriptor, Application host,
                                                Resources hostResources, String key) {
        HashSet<String> translucent = new HashSet<>();
        Map<Integer, Boolean> resolvedThemes = new HashMap<>();
        Resources resources = null;
        try {
            for (Map.Entry<String, PluginActivityInfo> entry : descriptor.getActivityInfos().entrySet()) {
                PluginActivityInfo info = entry.getValue();
                if (!String.valueOf(ActivityInfo.LAUNCH_MULTIPLE).equals(info.getLaunchMode()) || isLandscape(info)) {
                    continue;
                }
                int themeId = ResourceUtil.parseResId(info.getTheme());
                if (themeId == 0) {
                    themeId = descriptor.getApplicationTheme();
                }
                if (themeId == 0) {
                    continue;
                }
                if (resources == null) {
                    resources = PluginCreator.createPluginResource(host.getApplicationInfo().sourceDir,
                            hostResources, descriptor);
                    if (resources == null) {
                        return;
                    }
                }
                Boolean value = resolvedThemes.get(themeId);
                if (value == null) {
                    value = isTranslucent(resources, themeId);
                    resolvedThemes.put(themeId, value);
                }
                if (value) {
                    translucent.add(entry.getKey());
                }
            }
            if (key.equals(configurationKey(host))) {
                descriptor.setTranslucentStubActivities(key, translucent);
            }
        } finally {
            // API 30+ AssetManagers come from ResourcesManager and are not ours to close.
            if (resources != null && Build.VERSION.SDK_INT < 30) {
                resources.getAssets().close();
            }
        }
    }

    private static boolean isTranslucent(Resources resources, int themeId) {
        try {
            Resources.Theme theme = resources.newTheme();
            theme.applyStyle(themeId, true);
            TypedArray attributes = theme.obtainStyledAttributes(new int[]{android.R.attr.windowIsTranslucent});
            try {
                return attributes.getBoolean(0, false);
            } finally {
                attributes.recycle();
            }
        } catch (Resources.NotFoundException | UnsupportedOperationException e) {
            LogUtil.printException("StubActivityMappingProcessor.isTranslucent", e);
            return false;
        }
    }

    private static boolean isLandscape(PluginActivityInfo info) {
        return String.valueOf(SCREEN_ORIENTATION_LANDSCAPE).equals(info.getScreenOrientation());
    }

    @Override
    public String bindStub(PluginDescriptor pluginDescriptor, String pluginActivityClassName) {
        if (StubExact.isExact(pluginActivityClassName, PluginDescriptor.ACTIVITY)) {
            return pluginActivityClassName;
        }
        initStubPool();

        PluginActivityInfo info = pluginDescriptor.getActivityInfos().get(pluginActivityClassName);

        HashMap<String, List<String>> bindingMapping = null;
        int launchMode = (int)Long.parseLong(info.getLaunchMode());

        if (launchMode == ActivityInfo.LAUNCH_MULTIPLE) {

            if (isLandscape(info)) {
                return standardLandspaceActivity;
            }
            bindingMapping = needsTranslucentStub(pluginDescriptor, pluginActivityClassName)
                    ? standardActivityTranslucentMapping : standardActivityMapping;

        } else if (launchMode == ActivityInfo.LAUNCH_SINGLE_TASK) {

            bindingMapping = singleTaskActivityMapping;

        } else if (launchMode == ActivityInfo.LAUNCH_SINGLE_TOP) {

            bindingMapping = singleTopActivityMapping;

        } else if (launchMode == ActivityInfo.LAUNCH_SINGLE_INSTANCE) {

            bindingMapping = singleInstanceActivityMapping;

        }

        if (bindingMapping != null) {

            Iterator<Map.Entry<String, List<String>>> itr = bindingMapping.entrySet().iterator();
            String idleStubActivityName = null;

            while (itr.hasNext()) {
                Map.Entry<String, List<String>> entry = itr.next();
                List<String> list = entry.getValue();
                if (list == null || list.size() == 0) {
                    if (idleStubActivityName == null) {
                        idleStubActivityName = entry.getKey();
                        //这里找到空闲的stubactivity以后，还需继续遍历，用来检查是否pluginActivityClassName已经绑定过了
                    }
                } else {
                    if (list.get(0).equals(pluginActivityClassName)) {
                        //已绑定过，直接返回
                        return entry.getKey();
                    }
                }
            }

            //没有绑定到StubActivity，而且还有空余的stubActivity，进行绑定
            if (idleStubActivityName != null) {
                List<String> list = bindingMapping.get(idleStubActivityName);
                if (list == null) {
                    list = new ArrayList<String>();
                    bindingMapping.put(idleStubActivityName, list);
                }
                list.add(pluginActivityClassName);
                return idleStubActivityName;
            } else {
                //stub 不够用了
                LogUtil.e("stub不够用了，需要继续扩展stub占坑");
            }

        }

        //todo 或许需要一个default更保险一点？
        return "";
    }

    @Override
    public void unBindStub(String stubActivityName, String pluginActivityName) {
        initStubPool();

        LogUtil.v("unBindLaunchModeStubActivity", stubActivityName, pluginActivityName);

        if (reduce(singleTaskActivityMapping.get(stubActivityName), pluginActivityName)) {
            return;
        }

        if (reduce(singleInstanceActivityMapping.get(stubActivityName), pluginActivityName)) {
            return;
        }

        if (reduce(standardActivityMapping.get(stubActivityName), pluginActivityName)) {
            return;
        }

        if (reduce(standardActivityTranslucentMapping.get(stubActivityName), pluginActivityName)) {
            return;
        }

        if (reduce(singleTopActivityMapping.get(stubActivityName), pluginActivityName)) {
            return;
        }
    }

    private boolean reduce(List<String> pluginActivityList, String pluginActivityName) {
        if (pluginActivityList != null && pluginActivityList.size() > 0 && pluginActivityList.get(0).equals(pluginActivityName)) {
            LogUtil.v("unBindLaunchModeStubActivity", pluginActivityName);
            pluginActivityList.remove(pluginActivityName);
            return true;
        }
        return false;
    }

    @Override
    public boolean isStub(String className) {
        initStubPool();

        return standardActivityMapping.containsKey(className)
                || className.equals(standardLandspaceActivity)
                || standardActivityTranslucentMapping.containsKey(className)
                || singleTaskActivityMapping.containsKey(className)
                || singleTopActivityMapping.containsKey(className)
                || singleInstanceActivityMapping.containsKey(className);
    }

    @Override
    public String getBindedPluginClassName(String stubClassName) {

        //桥接的，不需要反查
        if(StubExact.isExact(stubClassName, PluginDescriptor.UNKOWN)) {
            return stubClassName;
        }

        if (stubClassName.equals(standardLandspaceActivity)) {
            //1对多的，没法反查
            return stubClassName;
        }

        String target = searchMapping(standardActivityMapping, stubClassName);
        if (target == null) {
            target = searchMapping(standardActivityTranslucentMapping, stubClassName);
        }
        if (target == null) {
            target = searchMapping(singleTaskActivityMapping, stubClassName);
        }
        if (target == null) {
            target = searchMapping(singleTopActivityMapping, stubClassName);
        }
        if (target == null) {
            target = searchMapping(singleInstanceActivityMapping, stubClassName);
        }
        if (target == null) {
            target = stubClassName;
        }
        return target;
    }

    private String searchMapping(HashMap<String, List<String>> bindingMapping, String stubClassName) {
        if (bindingMapping != null) {
            Iterator<Map.Entry<String, List<String>>> itr = bindingMapping.entrySet().iterator();
            while (itr.hasNext()) {
                Map.Entry<String, List<String>> entry = itr.next();
                String stubName = entry.getKey();
                if (stubName.equals(stubClassName)) {
                    List<String> list = entry.getValue();
                    if (list != null && list.size() > 0) {
                        return list.get(0);
                    } else {
                        LogUtil.e("searchMapping fail, stubClassName : " + stubClassName + " not bind anything");
                        return null;
                    }
                }
            }
        }
        LogUtil.e("searchMapping fail, bindingMapping is NULL");
        return null;
    }

    @Override
    public int getType() {
        return StubMappingProcessor.TYPE_ACTIVITY;
    }

    private static void loadStubActivity() {
        Intent launchModeIntent = new Intent();
        launchModeIntent.setAction(buildDefaultAction());
        launchModeIntent.setPackage(FairyGlobal.getHostApplication().getPackageName());

        List<ResolveInfo> list = FairyGlobal.getHostApplication().getPackageManager().queryIntentActivities(launchModeIntent, PackageManager.MATCH_DEFAULT_ONLY);

        if (list != null && list.size() >0) {
            for (ResolveInfo resolveInfo:
                    list) {
                if (resolveInfo.activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_TASK) {

                    singleTaskActivityMapping.put(resolveInfo.activityInfo.name, null);

                } else if (resolveInfo.activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_TOP) {

                    singleTopActivityMapping.put(resolveInfo.activityInfo.name, null);

                } else if (resolveInfo.activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_INSTANCE) {

                    singleInstanceActivityMapping.put(resolveInfo.activityInfo.name, null);

                } else if (resolveInfo.activityInfo.launchMode == ActivityInfo.LAUNCH_MULTIPLE) {

                    if (resolveInfo.activityInfo.theme == android.R.style.Theme_Translucent) {

                        standardActivityTranslucentMapping.put(resolveInfo.activityInfo.name, null);

                    } else if (resolveInfo.activityInfo.screenOrientation == SCREEN_ORIENTATION_LANDSCAPE) {

                        standardLandspaceActivity = resolveInfo.activityInfo.name;

                    } else {

                        standardActivityMapping.put(resolveInfo.activityInfo.name, null);

                    }
                }

            }
        }

    }

    private static void initStubPool() {

        if (isPoolInited) {
            return;
        }

        loadStubActivity();

        isPoolInited = true;
    }
}
