/*
 * Tencent is pleased to support the open source community by making wechat-matrix available.
 * Copyright (C) 2018 THL A29 Limited, a Tencent company. All rights reserved.
 * Licensed under the BSD 3-Clause License (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://opensource.org/licenses/BSD-3-Clause
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.tencent.matrix.trace.hacker;

import android.os.Build;
import android.os.Handler;
import android.os.Message;
import android.os.SystemClock;
import androidx.annotation.RequiresApi;

import com.tencent.matrix.trace.config.IssueFixConfig;
import com.tencent.matrix.trace.core.AppMethodBeat;
import com.tencent.matrix.util.MatrixLog;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Created by caichongyang on 2017/5/26.
 **/
public class ActivityThreadHacker {
    private static final String TAG = "Matrix.ActivityThreadHacker";
    private static long sApplicationCreateBeginTime = 0L;
    private static long sApplicationCreateEndTime = 0L;
    public static AppMethodBeat.IndexRecord sLastLaunchActivityMethodIndex = new AppMethodBeat.IndexRecord();
    public static AppMethodBeat.IndexRecord sApplicationCreateBeginMethodIndex = new AppMethodBeat.IndexRecord();
    public static int sApplicationCreateScene = Integer.MIN_VALUE;
    private static final HashSet<IApplicationCreateListener> listeners = new HashSet<>();
    private static boolean sIsCreatedByLaunchActivity = false;

    public static void addListener(IApplicationCreateListener listener) {
        synchronized (listeners) {
            listeners.add(listener);
        }
    }

    public static void removeListener(IApplicationCreateListener listener) {
        synchronized (listeners) {
            listeners.remove(listener);
        }
    }

    public interface IApplicationCreateListener {
        void onApplicationCreateEnd();
    }

    public static void hackSysHandlerCallback() {
        try {
            sApplicationCreateBeginTime = SystemClock.uptimeMillis();
            sApplicationCreateBeginMethodIndex = AppMethodBeat.getInstance().maskIndex("ApplicationCreateBeginMethodIndex");
            Class<?> forName = Class.forName("android.app.ActivityThread");
            Field field = forName.getDeclaredField("sCurrentActivityThread");
            field.setAccessible(true);
            Object activityThreadValue = field.get(forName);
            Field mH = forName.getDeclaredField("mH");
            mH.setAccessible(true);
            Object handler = mH.get(activityThreadValue);
            Class<?> handlerClass = handler.getClass().getSuperclass();
            if (null != handlerClass) {
                Field callbackField = handlerClass.getDeclaredField("mCallback");
                callbackField.setAccessible(true);
                Handler.Callback originalCallback = (Handler.Callback) callbackField.get(handler);
                HackCallback callback = new HackCallback(originalCallback);
                callbackField.set(handler, callback);
            }

            MatrixLog.i(TAG, "hook system handler completed. start:%s SDK_INT:%s", sApplicationCreateBeginTime, Build.VERSION.SDK_INT);
        } catch (Exception e) {
            MatrixLog.e(TAG, "hook system handler err! %s", e.getCause().toString());
        }
    }

    public static long getApplicationCost() {
        return ActivityThreadHacker.sApplicationCreateEndTime
                - ActivityThreadHacker.sApplicationCreateBeginTime;
    }

    public static long getEggBrokenTime() {
        return ActivityThreadHacker.sApplicationCreateBeginTime;
    }

    public static boolean isCreatedByLaunchActivity() {
        return sIsCreatedByLaunchActivity;
    }


    private final static class HackCallback implements Handler.Callback {
        private static final int LAUNCH_ACTIVITY = 100;
        private static final int CREATE_SERVICE = 114;
        private static final int RELAUNCH_ACTIVITY = 126;
        private static final int RECEIVER = 113;
        private static final int EXECUTE_TRANSACTION = 159; // for Android 9.0
        private static boolean isCreated = false;
        private static int hasPrint = Integer.MAX_VALUE;

        private final Handler.Callback mOriginalCallback;

        private static final int SERIVCE_ARGS = 115;
        private static final int STOP_SERVICE = 116;
        private static final int STOP_ACTIVITY_SHOW = 103;
        private static final int STOP_ACTIVITY_HIDE = 104;
        private static final int SLEEPING = 137;

        HackCallback(Handler.Callback callback) {
            this.mOriginalCallback = callback;
        }

        @Override
        public boolean handleMessage(Message msg) {
            if (IssueFixConfig.getsInstance().isEnableFixSpApply()) {
                if (Build.VERSION.SDK_INT >= 21 && Build.VERSION.SDK_INT <= 25) {
                    if (msg.what == SERIVCE_ARGS || msg.what == STOP_SERVICE
                            || msg.what == STOP_ACTIVITY_SHOW || msg.what == STOP_ACTIVITY_HIDE
                            || msg.what == SLEEPING) {
                            MatrixLog.i(TAG, "Fix SP ANR is enabled");
                            fix();
                        }
                }
            }

            if (!AppMethodBeat.isRealTrace()) {
                return null != mOriginalCallback && mOriginalCallback.handleMessage(msg);
            }

            boolean isLaunchActivity = isLaunchActivity(msg);

            if (hasPrint > 0) {
                MatrixLog.i(TAG, "[handleMessage] msg.what:%s begin:%s isLaunchActivity:%s SDK_INT=%s", msg.what, SystemClock.uptimeMillis(), isLaunchActivity, Build.VERSION.SDK_INT);
                hasPrint--;
            }

            if (!isCreated) {
                if (isLaunchActivity || msg.what == CREATE_SERVICE
                        || msg.what == RECEIVER) { // todo for provider
                    ActivityThreadHacker.sApplicationCreateEndTime = SystemClock.uptimeMillis();
                    ActivityThreadHacker.sApplicationCreateScene = msg.what;
                    isCreated = true;
                    sIsCreatedByLaunchActivity = isLaunchActivity;
                    MatrixLog.i(TAG, "application create end, sApplicationCreateScene:%d, isLaunchActivity:%s", msg.what, isLaunchActivity);
                    synchronized (listeners) {
                        for (IApplicationCreateListener listener : listeners) {
                            listener.onApplicationCreateEnd();
                        }
                    }
                }
            }
            return null != mOriginalCallback && mOriginalCallback.handleMessage(msg);
        }

        @RequiresApi(api = Build.VERSION_CODES.LOLLIPOP)
        private void fix() {
            try {
                Class cls = Class.forName("android.app.QueuedWork");
                Field field = cls.getDeclaredField("sPendingWorkFinishers");
                if (field != null) {
                    field.setAccessible(true);
                    ConcurrentLinkedQueue<Runnable> runnables = (ConcurrentLinkedQueue<Runnable>) field.get(null);
                    runnables.clear();
                    MatrixLog.i(TAG, "Fix SP ANR sPendingWorkFinishers.clear successful");
                }
            } catch (ClassNotFoundException e) {
                MatrixLog.e(TAG,
                        "Fix SP ANR ClassNotFoundException = " + e.getMessage());
                e.printStackTrace();
            } catch (IllegalAccessException e) {
                MatrixLog.e(TAG, "Fix SP ANR IllegalAccessException =" + e.getMessage());
                e.printStackTrace();
            } catch (NoSuchFieldException e) {
                MatrixLog.e(TAG, "Fix SP ANR NoSuchFieldException = " + e.getMessage());
                e.printStackTrace();
            } catch (Exception e) {
                MatrixLog.e(TAG, "Fix SP ANR Exception = " + e.getMessage());
                e.printStackTrace();
            }

        }

        private LaunchActivityDetector launchActivityDetector;

        private boolean isLaunchActivity(Message msg) {
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.O_MR1) {
                return msg.what == LAUNCH_ACTIVITY || msg.what == RELAUNCH_ACTIVITY;
            }
            if (msg.what != EXECUTE_TRANSACTION || msg.obj == null) {
                return msg.what == LAUNCH_ACTIVITY;
            }
            if (launchActivityDetector == null) {
                launchActivityDetector = new LaunchActivityDetector(msg.obj.getClass(), Build.VERSION.SDK_INT);
            }
            return launchActivityDetector.hasLaunchActivity(msg.obj);
        }
    }

    static final class LaunchActivityDetector {
        private final Method getTransactionItems;
        private Method getCallbacks;
        private boolean callbacksResolved;

        LaunchActivityDetector(Class<?> transactionClass, int sdkInt) {
            getTransactionItems = sdkInt >= 35 ? findMethod(transactionClass, "getTransactionItems") : null;
        }

        boolean hasLaunchActivity(Object transaction) {
            List<?> items = readItems(getTransactionItems, transaction);
            // Android 15 can still use the legacy representation when bundling is disabled.
            if (items == null) {
                if (!callbacksResolved) {
                    getCallbacks = findMethod(transaction.getClass(), "getCallbacks");
                    callbacksResolved = true;
                }
                items = readItems(getCallbacks, transaction);
            }

            // A pending transaction can already contain items before the launch request.
            if (items != null) {
                for (Object item : items) {
                    if (item != null && item.getClass().getName().endsWith(".LaunchActivityItem")) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static Method findMethod(Class<?> type, String name) {
            try {
                Method method = type.getDeclaredMethod(name);
                method.setAccessible(true);
                return method;
            } catch (Exception e) {
                MatrixLog.w(TAG, "[isLaunchActivity] cannot access %s: %s", name, e);
                return null;
            }
        }

        private static List<?> readItems(Method method, Object transaction) {
            if (method == null) {
                return null;
            }
            try {
                return (List<?>) method.invoke(transaction);
            } catch (Exception e) {
                MatrixLog.e(TAG, "[isLaunchActivity] %s", e);
                return null;
            }
        }
    }
}
