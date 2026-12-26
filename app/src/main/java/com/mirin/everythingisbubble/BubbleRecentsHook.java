package com.mirin.everythingisbubble;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.Process;
import android.os.UserHandle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class BubbleRecentsHook implements IXposedHookLoadPackage {
    private static final String TAG = "EverythingIsBubble";
    private static final String OPTION_TAG = "everything_is_bubble_option";

    private static final Set<String> TARGET_PACKAGES = new HashSet<>(Arrays.asList(
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher3"
    ));

    private static final String TASK_MENU_VIEW_CLASS = "com.android.quickstep.views.TaskMenuView";
    private static final String SYSTEM_UI_PROXY_CLASS = "com.android.quickstep.SystemUiProxy";
    private static final String ENTRY_POINT_CLASS = "com.android.wm.shell.shared.bubbles.logging.EntryPoint";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !TARGET_PACKAGES.contains(lpparam.packageName)) {
            return;
        }

        final String pkgName = lpparam.packageName;
        final ClassLoader classLoader = lpparam.classLoader;

        try {
            Class<?> taskMenuViewClass = XposedHelpers.findClass(TASK_MENU_VIEW_CLASS, classLoader);
            XposedBridge.hookAllMethods(taskMenuViewClass, "addMenuOptions", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        injectBubbleOption((LinearLayout) param.thisObject, pkgName, classLoader);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + ": failed to inject bubble option: " + t);
                    }
                }
            });
            XposedBridge.log(TAG + ": hooked TaskMenuView.addMenuOptions in " + pkgName);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to hook " + pkgName + ": " + t);
        }
    }

    private void injectBubbleOption(LinearLayout taskMenuView, String pkgName, ClassLoader classLoader) {
        if (taskMenuView == null) {
            return;
        }

        LinearLayout optionLayout = getOptionLayout(taskMenuView);
        if (optionLayout == null) {
            XposedBridge.log(TAG + ": optionLayout is null");
            return;
        }

        if (optionLayout.findViewWithTag(OPTION_TAG) != null) {
            return;
        }

        Context context = taskMenuView.getContext();
        Resources res = context.getResources();

        int layoutId = res.getIdentifier("task_view_menu_option", "layout", pkgName);
        int iconViewId = res.getIdentifier("icon", "id", pkgName);
        int textViewId = res.getIdentifier("text", "id", pkgName);
        int bgResId = res.getIdentifier("app_chip_menu_item_bg", "drawable", pkgName);
        int bubbleIconResId = res.getIdentifier("ic_bubble_button", "drawable", pkgName);
        int bubbleLabelResId = res.getIdentifier("bubble", "string", pkgName);

        if (layoutId == 0) {
            XposedBridge.log(TAG + ": layout/task_view_menu_option not found in " + pkgName);
            return;
        }

        Object recentsViewContainer = getObjectFieldOrNull(taskMenuView, "recentsViewContainer");
        LayoutInflater inflater = null;
        if (recentsViewContainer != null) {
            try {
                inflater = (LayoutInflater) XposedHelpers.callMethod(recentsViewContainer, "getLayoutInflater");
            } catch (Throwable ignored) {
            }
        }
        if (inflater == null) {
            inflater = LayoutInflater.from(context);
        }

        View inflated = inflater.inflate(layoutId, taskMenuView, false);
        if (!(inflated instanceof LinearLayout)) {
            XposedBridge.log(TAG + ": inflated menu option is not a LinearLayout");
            return;
        }

        LinearLayout optionView = (LinearLayout) inflated;
        optionView.setTag(OPTION_TAG);

        if (bgResId != 0) {
            try {
                Drawable bg = res.getDrawable(bgResId, context.getTheme());
                if (bg != null) {
                    optionView.setBackground(bg);
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": failed to set menu option background: " + t);
            }
        }

        if (iconViewId != 0) {
            View iconView = optionView.findViewById(iconViewId);
            if (iconView != null && bubbleIconResId != 0) {
                // In Pixel Launcher / Launcher3 this view is not guaranteed to be an ImageView.
                iconView.setBackgroundResource(bubbleIconResId);
            }
        }

        if (textViewId != 0) {
            View labelView = optionView.findViewById(textViewId);
            if (labelView instanceof TextView) {
                String label = "Bubble";
                if (bubbleLabelResId != 0) {
                    try {
                        label = res.getString(bubbleLabelResId);
                    } catch (Throwable ignored) {
                    }
                }
                ((TextView) labelView).setText(label);
            }
        }

        applyOrientationLayoutParams(taskMenuView, optionView, recentsViewContainer);

        optionView.setOnClickListener(v -> {
            try {
                launchTaskAsBubble(taskMenuView, context, classLoader);
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": failed to launch task as bubble: " + t);
            }
        });

        optionLayout.addView(optionView);
    }

    private LinearLayout getOptionLayout(LinearLayout taskMenuView) {
        try {
            Object layout = XposedHelpers.callMethod(taskMenuView, "getOptionLayout");
            if (layout instanceof LinearLayout) {
                return (LinearLayout) layout;
            }
        } catch (Throwable ignored) {
        }
        Object field = getObjectFieldOrNull(taskMenuView, "optionLayout");
        if (field instanceof LinearLayout) {
            return (LinearLayout) field;
        }
        field = getObjectFieldOrNull(taskMenuView, "mOptionLayout");
        if (field instanceof LinearLayout) {
            return (LinearLayout) field;
        }
        return null;
    }

    private void applyOrientationLayoutParams(
            LinearLayout taskMenuView,
            LinearLayout optionView,
            Object recentsViewContainer
    ) {
        try {
            ViewGroup.LayoutParams rawParams = optionView.getLayoutParams();
            if (!(rawParams instanceof LinearLayout.LayoutParams)) {
                return;
            }
            Object taskView = XposedHelpers.callMethod(taskMenuView, "getTaskView");
            if (taskView == null || recentsViewContainer == null) {
                return;
            }
            Object orientationHandler = XposedHelpers.callMethod(taskView, "getPagedOrientationHandler");
            Object deviceProfile = XposedHelpers.callMethod(recentsViewContainer, "getDeviceProfile");
            if (orientationHandler != null && deviceProfile != null) {
                XposedHelpers.callMethod(
                        orientationHandler,
                        "setLayoutParamsForTaskMenuOptionItem",
                        rawParams,
                        optionView,
                        deviceProfile
                );
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": could not apply orientation layout params: " + t);
        }
    }

    private void launchTaskAsBubble(LinearLayout taskMenuView, Context context, ClassLoader classLoader) {
        Object taskContainer = XposedHelpers.callMethod(taskMenuView, "getTaskContainer");
        if (taskContainer == null) {
            XposedBridge.log(TAG + ": taskContainer is null");
            return;
        }

        Object task = getObjectFieldOrNull(taskContainer, "task");
        if (task == null) {
            XposedBridge.log(TAG + ": task is null");
            return;
        }

        Object taskKey = getObjectFieldOrNull(task, "key");
        if (taskKey == null) {
            XposedBridge.log(TAG + ": task.key is null");
            return;
        }

        Intent baseIntent = (Intent) getObjectFieldOrNull(taskKey, "baseIntent");
        ComponentName baseActivity = (ComponentName) getObjectFieldOrNull(taskKey, "baseActivity");
        int userId = getIntFieldOrDefault(taskKey, "userId", 0);

        String targetPkg = resolveTargetPackage(baseIntent, baseActivity);
        Intent bubbleIntent = buildBubbleIntent(context, baseIntent, targetPkg);
        if (bubbleIntent == null) {
            XposedBridge.log(TAG + ": could not construct bubble intent for pkg=" + targetPkg);
            return;
        }

        UserHandle userHandle = resolveUserHandle(userId);

        try {
            XposedHelpers.callMethod(taskMenuView, "close", true);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to close TaskMenuView: " + t);
        }

        Object systemUiProxy = getSystemUiProxy(context, classLoader);
        if (systemUiProxy == null) {
            XposedBridge.log(TAG + ": SystemUiProxy instance is null");
            return;
        }

        invokeShowAppBubble(systemUiProxy, bubbleIntent, userHandle, classLoader);
    }

    private String resolveTargetPackage(Intent baseIntent, ComponentName baseActivity) {
        if (baseActivity != null && baseActivity.getPackageName() != null) {
            return baseActivity.getPackageName();
        }
        if (baseIntent != null) {
            if (baseIntent.getPackage() != null) {
                return baseIntent.getPackage();
            }
            if (baseIntent.getComponent() != null && baseIntent.getComponent().getPackageName() != null) {
                return baseIntent.getComponent().getPackageName();
            }
        }
        return null;
    }

    private Intent buildBubbleIntent(Context context, Intent baseIntent, String targetPkg) {
        Intent intent = null;
        if (baseIntent != null) {
            intent = new Intent(baseIntent);
        } else if (targetPkg != null) {
            PackageManager pm = context.getPackageManager();
            if (pm != null) {
                intent = pm.getLaunchIntentForPackage(targetPkg);
            }
        }

        if (intent == null) {
            return null;
        }

        if (intent.getPackage() == null) {
            String pkg = targetPkg;
            if (pkg == null && intent.getComponent() != null) {
                pkg = intent.getComponent().getPackageName();
            }
            if (pkg == null) {
                return null;
            }
            intent.setPackage(pkg);
        }

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    private UserHandle resolveUserHandle(int userId) {
        try {
            Method ofMethod = UserHandle.class.getMethod("of", int.class);
            Object result = ofMethod.invoke(null, userId);
            if (result instanceof UserHandle) {
                return (UserHandle) result;
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": UserHandle.of(" + userId + ") failed, using myUserHandle: " + t);
        }
        return Process.myUserHandle();
    }

    private Object getSystemUiProxy(Context context, ClassLoader classLoader) {
        Class<?> proxyClass = XposedHelpers.findClass(SYSTEM_UI_PROXY_CLASS, classLoader);
        Object instanceHolder = XposedHelpers.getStaticObjectField(proxyClass, "INSTANCE");
        if (instanceHolder == null) {
            return null;
        }
        return XposedHelpers.callMethod(instanceHolder, "get", context);
    }

    private void invokeShowAppBubble(
            Object systemUiProxy,
            Intent intent,
            UserHandle userHandle,
            ClassLoader classLoader
    ) {
        Object entryPoint = resolveEntryPoint(classLoader);
        Method bestMethod = null;
        int bestArity = -1;

        for (Method method : systemUiProxy.getClass().getMethods()) {
            if (!"showAppBubble".equals(method.getName())) {
                continue;
            }
            int arity = method.getParameterTypes().length;
            if (arity == 4 || arity == 3 || arity == 2) {
                if (bestMethod == null || arity > bestArity) {
                    bestMethod = method;
                    bestArity = arity;
                }
            }
        }

        if (bestMethod == null) {
            XposedBridge.log(TAG + ": no compatible showAppBubble method found on SystemUiProxy");
            return;
        }

        try {
            switch (bestArity) {
                case 4:
                    bestMethod.invoke(systemUiProxy, intent, userHandle, entryPoint, null);
                    break;
                case 3:
                    bestMethod.invoke(systemUiProxy, intent, userHandle, entryPoint);
                    break;
                case 2:
                    bestMethod.invoke(systemUiProxy, intent, userHandle);
                    break;
                default:
                    return;
            }
            XposedBridge.log(TAG + ": invoked showAppBubble/" + bestArity + " for " + intent.getPackage());
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": showAppBubble/" + bestArity + " invocation failed: " + t);
        }
    }

    private Object resolveEntryPoint(ClassLoader classLoader) {
        try {
            Class<?> entryPointClass = XposedHelpers.findClass(ENTRY_POINT_CLASS, classLoader);
            return XposedHelpers.getStaticObjectField(entryPointClass, "LAUNCHER_ICON_MENU");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to resolve EntryPoint.LAUNCHER_ICON_MENU: " + t);
            return null;
        }
    }

    private Object getObjectFieldOrNull(Object obj, String fieldName) {
        try {
            return XposedHelpers.getObjectField(obj, fieldName);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private int getIntFieldOrDefault(Object obj, String fieldName, int defaultValue) {
        try {
            return XposedHelpers.getIntField(obj, fieldName);
        } catch (Throwable ignored) {
            return defaultValue;
        }
    }
}
