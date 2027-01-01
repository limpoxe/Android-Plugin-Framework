package com.limpoxe.fairy.core.proxy.systemservice;

import android.content.Context;
import android.os.Build;

import com.limpoxe.fairy.core.FairyGlobal;
import com.limpoxe.fairy.core.android.HackToast;
import com.limpoxe.fairy.core.proxy.MethodDelegate;
import com.limpoxe.fairy.core.proxy.MethodProxy;
import com.limpoxe.fairy.core.proxy.ProxyUtil;
import com.limpoxe.fairy.util.FakeUtil;
import com.limpoxe.fairy.util.LogUtil;
import com.limpoxe.fairy.util.RefInvoker;

import java.lang.reflect.Method;

/**
 * Created by cailiming on 21/4/24.
 */
public class AndroidWidgetToast extends MethodProxy {

    static {
        if (Build.VERSION.SDK_INT >= 30) {
            sMethods.put("enqueueToast", new enqueueToast());
            sMethods.put("cancelToast", new cancelToast());
            sMethods.put("finishToken", new finishToken());
        }
    }

    public static void installProxy() {
        if (Build.VERSION.SDK_INT >= 30) {
            LogUtil.d("安装AndroidWidgetToastProxy");
            Object androidAppINotificationStubProxy = HackToast.getService();
            Object androidAppINotificationStubProxyProxy = ProxyUtil.createProxy(androidAppINotificationStubProxy, new AndroidWidgetToast());
            HackToast.setService(androidAppINotificationStubProxyProxy);
            LogUtil.d("安装完成");
        }
    }

    public static class enqueueToast extends MethodDelegate {
        @Override
        public Object beforeInvoke(Object target, Method method, Object[] args) {
            LogUtil.v("beforeInvoke", method.getName());
            String hostPackageName = FairyGlobal.getHostApplication().getPackageName();
            Object tn = args[2];
            RefInvoker.setField(tn, tn.getClass(), "mPackageName", hostPackageName);
            Object presenter = RefInvoker.getField(tn, tn.getClass(), "mPresenter");
            if (presenter != null) {
                RefInvoker.setField(presenter, presenter.getClass(), "mPackageName", hostPackageName);
                if (Build.VERSION.SDK_INT >= 34) {
                    // Android 14 显示时用缓存的包名覆盖 LayoutParams.packageName。
                    RefInvoker.setField(presenter, presenter.getClass(), "mContextPackageName", hostPackageName);
                } else {
                    Context context = (Context) RefInvoker.getField(presenter, presenter.getClass(), "mContext");
                    if (context != null) {
                        RefInvoker.setField(presenter, presenter.getClass(), "mContext", FakeUtil.fakeContext(context));
                    }
                }
            }
            return super.beforeInvoke(target, method, args);
        }
    }

    public static class cancelToast extends MethodDelegate {
        @Override
        public Object beforeInvoke(Object target, Method method, Object[] args) {
            LogUtil.v("beforeInvoke", method.getName(), args[0]);
            args[0] = FairyGlobal.getHostApplication().getPackageName();
            return super.beforeInvoke(target, method, args);
        }
    }

    public static class finishToken extends MethodDelegate {
        @Override
        public Object beforeInvoke(Object target, Method method, Object[] args) {
            LogUtil.v("beforeInvoke", method.getName(), args[0]);
            args[0] = FairyGlobal.getHostApplication().getPackageName();
            return super.beforeInvoke(target, method, args);
        }
    }

}
