package com.fajralarm.app.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

class AlarmDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Toast.makeText(context, "تم تفعيل حماية منع المسح (Prevent Uninstall نشط)", Toast.LENGTH_SHORT).show()
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "إيقاف هذه الصلاحية يسمح بإلغاء تثبيت Fo2 وتخطي المنبهات النشطة."
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Toast.makeText(context, "تم إيقاف حماية منع المسح للمنبه", Toast.LENGTH_SHORT).show()
    }
}
