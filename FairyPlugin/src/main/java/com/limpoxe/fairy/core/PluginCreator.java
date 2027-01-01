package com.limpoxe.fairy.core;

import android.annotation.TargetApi;
import android.app.Application;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.content.res.loader.ResourcesLoader;
import android.content.res.loader.ResourcesProvider;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import com.limpoxe.fairy.content.LoadedPlugin;
import com.limpoxe.fairy.content.PluginDescriptor;
import com.limpoxe.fairy.core.android.HackAssetManager;
import com.limpoxe.fairy.manager.PluginManagerHelper;
import com.limpoxe.fairy.util.LogUtil;

import java.io.File;
import java.util.List;

public class PluginCreator {

	private PluginCreator() {
	}

	/**
	 * 根据插件apk文件，创建插件dex的classloader
	 * 
	 * @param absolutePluginApkPath
	 *            插件apk文件路径
	 * @return
	 */
	public static ClassLoader createPluginClassLoader(String pluginPackageName,
													  String absolutePluginApkPath,
													  String absolutePluginDalvikCachePath,
													  String absolutePluginNativeLibPath,
													  boolean isStandalone,
													  String[] dependences,
													  List<String> pluginApkMultDexPath) {

		File optDir = new File(absolutePluginDalvikCachePath);
		optDir.mkdirs();

		File libDir = new File(absolutePluginNativeLibPath);
		libDir.mkdirs();

		LogUtil.v(absolutePluginApkPath, optDir.getAbsolutePath(), libDir.getAbsolutePath());

		return new PluginClassLoader(pluginPackageName, "", new RealPluginClassLoader(
				pluginPackageName,
				absolutePluginApkPath,
				dependences,// 插件依赖的插件, 通常情况独立插件无子依赖, 此处参数size一般是0，但实际也可以依赖其他基础独立插件包，
							// 也即独立插件之间也可以建立依赖关系，前提和非独立插件一样，被依赖的插件不可以包含资源
				optDir.getAbsolutePath(),
				libDir.getAbsolutePath(),
				isStandalone ? pluginApkMultDexPath : null,
				isStandalone));
	}

	/**
	 * 根据插件apk文件，创建插件资源文件，同时绑定宿主程序的资源，这样就可以在插件中使用宿主程序的资源。
	 *
	 * @return
	 */
	public static Resources createPluginResource(String mainApkPath, Resources mainRes, PluginDescriptor pluginDescriptor) {
		if (!pluginDescriptor.isBroken()) {
			String absolutePluginApkPath = pluginDescriptor.getInstalledPath();
			boolean isStandalone = pluginDescriptor.isStandalone();
			String[] dependencies = pluginDescriptor.getDependencies();

			try {
				if (Build.VERSION.SDK_INT >= 30) {
					return Api30.createPluginResource(mainApkPath, mainRes, pluginDescriptor);
				}
				String[] assetPaths = buildAssetPath(isStandalone, mainApkPath,
						absolutePluginApkPath, dependencies);
				AssetManager assetMgr = AssetManager.class.newInstance();
				HackAssetManager hackAssetManager = new HackAssetManager(assetMgr);
				for(String path : assetPaths) {
					hackAssetManager.addAssetPath(path);
				}
				// Kitkat needs this method call, Lollipop doesn't. However, it doesn't seem to cause any harm
				// in L, so we do it unconditionally.
				hackAssetManager.ensureStringBlocks();

				Resources pluginRes = new PluginResourceWrapper(assetMgr, mainRes.getDisplayMetrics(),
						mainRes.getConfiguration(), pluginDescriptor);

				return pluginRes;
			} catch (Exception e) {
                LogUtil.printException("创建插件res失败：" + absolutePluginApkPath, e);
			}
        }
		return null;
	}

	@TargetApi(30)
	private static final class Api30 {
		private static String hostApkPath;
		private static ResourcesLoader hostLoader;

		static Resources createPluginResource(String mainApkPath, Resources mainRes, PluginDescriptor descriptor)
				throws Exception {
			String pluginPath = descriptor.getInstalledPath();
			PackageManager pm = FairyGlobal.getHostApplication().getPackageManager();
			PackageInfo archive = pm.getPackageArchiveInfo(pluginPath, 0);
			if (archive == null || archive.applicationInfo == null) {
				throw new PackageManager.NameNotFoundException(pluginPath);
			}
			ApplicationInfo app = archive.applicationInfo;
			app.sourceDir = app.publicSourceDir = pluginPath;
			Resources resources = pm.getResourcesForApplication(app);
			AssetManager archiveAssets = resources.getAssets();

			// A unique loader key keeps the wrapper's mutable configuration off cached archive assets.
			ResourcesLoader isolation = new ResourcesLoader();
			if (descriptor.isStandalone()) {
				resources.addLoaders(isolation);
			} else {
				resources.addLoaders(isolation, getHostLoader(mainApkPath));
			}
			AssetManager assets = resources.getAssets();
			if (assets == archiveAssets) {
				throw new IllegalStateException("Plugin resources share the archive AssetManager");
			}
			return new PluginResourceWrapper(assets, mainRes.getDisplayMetrics(), mainRes.getConfiguration(), descriptor);
		}

		private static synchronized ResourcesLoader getHostLoader(String apkPath) throws java.io.IOException {
			if (!apkPath.equals(hostApkPath)) {
				ResourcesLoader loader = new ResourcesLoader();
				try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(new File(apkPath), ParcelFileDescriptor.MODE_READ_ONLY)) {
					loader.addProvider(ResourcesProvider.loadFromApk(fd));
				}
				// The same host provider can be reused without retaining any plugin resources.
				hostApkPath = apkPath;
				hostLoader = loader;
			}
			return hostLoader;
		}
	}

	private static String[] buildAssetPath(boolean isStandalone, String app, String plugin, String[] dependencies) {
		dependencies = null;//暂不支持资源多级依赖, 会导致插件难以维护
		String[] assetPaths = new String[isStandalone ? 1 : (2 + (dependencies==null?0:dependencies.length))];

//		if (!isStandalone) {
//			// 不可更改顺序否则不能兼容4.x
//			assetPaths[0] = app;
//			assetPaths[1] = plugin;
//			if ("vivo".equalsIgnoreCase(Build.BRAND) || "oppo".equalsIgnoreCase(Build.BRAND)
//					|| "Coolpad".equalsIgnoreCase(Build.BRAND)) {
//				// 但是！！！如是OPPO或者vivo4.x系统的话 ，要吧这个顺序反过来，否则在混合模式下会找不到资源
//				assetPaths[0] = plugin;
//				assetPaths[1] = app;
//			}
//			LogUtil.d("create Plugin Resource from: ", assetPaths[0], assetPaths[1]);
//		} else {
//			assetPaths[0] = plugin;
//			LogUtil.d("create Plugin Resource from: ", assetPaths[0]);
//		}

		// 不可更改顺序否则不能兼容4.x，如华为P7-Android4.4.2
		assetPaths[0] = plugin;
		LogUtil.v("create Plugin Resource from: ", plugin);

        if (!isStandalone) {
			if (dependencies != null) {
				//插件间资源依赖，这里需要遍历添加dependencies
				//这里只处理1级依赖，若被依赖的插件又依赖其他插件，这里不做支持
				//插件依赖插件，如果被依赖的插件中包含资源文件，则需要在所有的插件中提供public.xml文件来分组资源id
				for(int i = 0; i < dependencies.length; i++) {
					PluginDescriptor pd = PluginManagerHelper.getPluginDescriptorByPluginId(dependencies[i]);
					if (pd != null) {
						assetPaths[1+ i] = pd.getInstalledPath();
						LogUtil.v("create Plugin Resource from: ", assetPaths[1+ i]);
					} else {
						assetPaths[1+ i] = "";
					}
				}
			}
			assetPaths[assetPaths.length -1] = app;
			LogUtil.v("create Plugin Resource from: ", app);
		}

		return assetPaths;

	}


	/**
	private static String[] buildAssetPath(boolean isStandalone, String host, String plugin, String[] dependencies) {


	 	//暂不支持资源多级依赖, 因为目前资源id采用type分组，
	 	//多级依赖编译时在type不变的情况下需要同时配合分段来完成，过于复杂。
	 	//除非采用aapt-packageId分组方式
	 	//
		dependencies = null;

		ArrayList<String> paths = new ArrayList<String>();
		AssetManager hostAssetsManager = PluginLoader.getHostApplication().getAssets();
		Integer pathCount = (Integer)RefInvoker.invokeMethod(hostAssetsManager,
				AssetManager.class, "getStringBlockCount", null, null);
		if (pathCount != null) {
			for(int cookie = 0; cookie < pathCount; cookie++) {
				String assetsPath = (String)RefInvoker.invokeMethod(hostAssetsManager,
						AssetManager.class, "getCookieName",
						new Class[]{int.class}, new Object[]{cookie + 1});
				if(!TextUtils.isEmpty(assetsPath)) {
					//不可更改顺序否则不能兼容4.x，如华为P7-Android4.4.2
					if (!assetsPath.equals(host)) {
						paths.add(assetsPath);
						LogUtil.d("create Plugin Resource from: ", assetsPath);
					} else {
						paths.add(plugin);
						LogUtil.d("create Plugin Resource from: ", plugin);
						if (!isStandalone) {
							if (dependencies != null) {
								//插件间资源依赖，需要遍历添加dependencies
								//这里只处理1级依赖，若被依赖的插件又依赖其他插件，这里不做支持
								//插件依赖插件，如果被依赖的插件中包含资源文件，则需要在所有的插件中提供public.xml文件来分组和分段资源id
								for(int j = 0; j < dependencies.length; j++) {
									PluginDescriptor pd = PluginManagerHelper.getPluginDescriptorByPluginId(dependencies[j]);
									if (pd != null) {
										paths.add(pd.getInstalledPath());
										LogUtil.d("create Plugin Resource from: ", pd.getInstalledPath());
									}
								}
							}
							paths.add(assetsPath);
							LogUtil.d("create Plugin Resource from: ", assetsPath);

						}
					}
				}
			}
		}
		return paths.toArray(new String[paths.size()]);
	}*/

	/**
	 * 创建插件的Context
	 * @return
	 */
	public static Context createPluginContext(PluginDescriptor pluginDescriptor, Context base, Resources pluginRes,
												  ClassLoader pluginClassLoader) {
		return new PluginContextTheme(pluginDescriptor, base, pluginRes, pluginClassLoader);
	}

	/*package*/ static Context getNewPluginApplicationContext(PluginDescriptor pluginDescriptor, boolean shouldCreate) {
		if (pluginDescriptor == null) {
			return null;
		}
		//插件可能尚未初始化，确保使用前已经初始化
		final LoadedPlugin plugin;
		if (shouldCreate) {
			plugin = PluginLauncher.instance().startPlugin(pluginDescriptor);
		} else {
			plugin = PluginLauncher.instance().getRunningPlugin(pluginDescriptor.getPackageName());
		}
		if (plugin != null) {
			PluginContextTheme newContext = (PluginContextTheme)PluginCreator.createPluginContext(
					((PluginContextTheme) plugin.pluginContext).getPluginDescriptor(),
					FairyGlobal.getHostApplication().getBaseContext(), plugin.pluginResource, plugin.pluginClassLoader);

			newContext.setPluginApplication(plugin.pluginApplication);

			newContext.setTheme(pluginDescriptor.getApplicationTheme());

			return newContext;
		}

		return null;
	}

    /*package*/ static Context getNewPluginApplicationContext(String pluginId) {
		PluginDescriptor descriptor = PluginManagerHelper.getPluginDescriptorByFragmentId(pluginId);
        return getNewPluginApplicationContext(descriptor, true);
    }

    /**
     * 根据当前插件的默认Context, 为当前插件的组件创建一个单独的context
     *
     * @param pluginContext
     * @param base  由系统创建的Context。 其实际类型应该是ContextImpl
     * @return
     */
    public static Context createNewPluginComponentContext(Context pluginContext, Context base, int theme) {
        PluginContextTheme newContext = null;
        if (pluginContext != null) {
            newContext = (PluginContextTheme)PluginCreator.createPluginContext(((PluginContextTheme) pluginContext).getPluginDescriptor(),
                    base, pluginContext.getResources(),
                    (ClassLoader) pluginContext.getClassLoader());

            newContext.setPluginApplication((Application) ((PluginContextTheme) pluginContext).getApplicationContext());
            
            if (theme == 0) {
				newContext.setTheme(FairyGlobal.getHostApplication().getApplicationContext().getApplicationInfo().theme);
			} else {
				newContext.setTheme(theme);
			}
        }
        return newContext;
    }
}
