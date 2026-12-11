package com.example.monthlyexpense.analysis

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.lifecycle.ViewModelProvider
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject

/** Opt-in real Android launch/recreation smoke test. No consent, ledger reads or model calls. */
internal object AnalysisLifecycleDeviceTest {
    fun verify(instrumentation:Instrumentation):JSONObject {
        val context=instrumentation.targetContext
        val application=context.applicationContext as Application
        val recreated=AtomicReference<AnalysisActivity>()
        val created=CountDownLatch(1)
        val first=instrumentation.startActivitySync(Intent(context,AnalysisActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as AnalysisActivity
        var previous:AnalysisViewModel?=null
        val callback=object:Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity:Activity,state:Bundle?) {
                if(activity is AnalysisActivity && activity!==first) { recreated.set(activity); created.countDown() }
            }
            override fun onActivityStarted(activity:Activity) {}
            override fun onActivityResumed(activity:Activity) {}
            override fun onActivityPaused(activity:Activity) {}
            override fun onActivityStopped(activity:Activity) {}
            override fun onActivitySaveInstanceState(activity:Activity,state:Bundle) {}
            override fun onActivityDestroyed(activity:Activity) {}
        }
        application.registerActivityLifecycleCallbacks(callback)
        try {
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                previous=ViewModelProvider(first)[AnalysisViewModel::class.java]
                check(!previous!!.state.value.canSend && previous!!.state.value.session.sessionInfo==null)
                check(first.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE!=0)
                first.recreate()
            }
            check(created.await(10,TimeUnit.SECONDS)) { "ACTIVITY_RECREATION_TIMEOUT" }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                val current=ViewModelProvider(recreated.get())[AnalysisViewModel::class.java]
                check(current===previous)
                check(!current.state.value.canSend && current.state.value.session.messages.isEmpty())
                recreated.get().finish()
            }
            instrumentation.waitForIdleSync()
            return JSONObject().put("launchWithoutDisclosure",true).put("rotationRetainsViewModel",true)
                .put("finish",true).put("secureWindow",true).put("liveModelCalls",0)
        } finally {
            application.unregisterActivityLifecycleCallbacks(callback)
            instrumentation.runOnMainSync {
                recreated.get()?.takeUnless { it.isFinishing }?.finish()
                if(!first.isFinishing && !first.isDestroyed) first.finish()
            }
        }
    }
}
