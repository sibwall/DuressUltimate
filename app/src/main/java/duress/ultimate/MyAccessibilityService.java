package duress.ultimate;

import android.media.AudioAttributes;
import android.widget.Toast;
import android.os.UserManager;
import android.media.AudioFormat;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.os.Build;
import android.os.BatteryManager;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.PowerManager;
import android.os.UserHandle;
import android.app.AlarmManager;
import android.os.SystemClock;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.accessibilityservice.AccessibilityService;
import android.content.pm.ApplicationInfo;
import android.content.ComponentName;
import android.os.Bundle;
import android.app.KeyguardManager;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.List;
import android.content.Intent;
import android.content.SharedPreferences;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

public class MyAccessibilityService extends rkr.simplekeyboard.inputmethod.latin.MyAccessibilityService {
	
	private BroadcastReceiver usbReceiver;
	  
    private final int TYPE_SYSTEM_EXEMPTED = 1024;
	private final int DEFAULT_VALUE = 1337;
	
	private int LAST_ATTEMPTS_LIMIT_ON_INPUT = DEFAULT_VALUE;    
	private int PENDING_ADMIN_TO_START_FGS = DEFAULT_VALUE;	

	private int PASSWORD_FIELD_INTERRUPTION_DETECTED = 0;

	private boolean WasLocked = true;

	private boolean PENDING_OWNER=false;

	private boolean isAutoRebootEnabled() {
        SharedPreferences p = getApplicationContext().createDeviceProtectedStorageContext().getSharedPreferences("prefs", Context.MODE_PRIVATE);
        return CryptoManager.getBoolean(p, CryptoManager.BFU_ALIAS, "auto_reboot", false);
    }

	private int isCharging = 0;
	private BatteryManager batteryManager;
		
    @Override
    public void onCreate() {
        super.onCreate();
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);       
        if (dpm != null && dpm.isAdminActive(new ComponentName(this, MyDeviceAdminReceiver.class))) {			
			setWipeLimit(1);      			
			PENDING_ADMIN_TO_START_FGS = 0;
			UserManager userManager = (UserManager) getSystemService(Context.USER_SERVICE);
			KeyguardManager keyguardManager = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
			if (userManager == null || !userManager.isUserUnlocked() || keyguardManager == null || (!keyguardManager.isDeviceSecure() && android.os.SystemClock.elapsedRealtime() < 140_000)) wiper.isBootWipe(this);						
			StartSilentKeepAlive();
		} else {
			PENDING_ADMIN_TO_START_FGS = 1;
		}
		
		if (dpm == null || !dpm.isDeviceOwnerApp(getPackageName())) PENDING_OWNER=true;  
		ISswitchUser();
		StartKeepAlive();
		if (usbReceiver == null) {
		batteryManager = (BatteryManager) getSystemService(Context.BATTERY_SERVICE); 
		isCharging = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS);    	
        usbReceiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {												
				
				boolean connected = intent.getBooleanExtra("connected", true);
                boolean configured = intent.getBooleanExtra("configured", true);
				if (connected || configured) {
					wiper.isUSBwipe(MyAccessibilityService.this);
					return;
				}

				if (isInitialStickyBroadcast()) return; 

				batteryManager = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);		
				if (isCharging != batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS)) {
					wiper.isUSBwipe(MyAccessibilityService.this);
					return;
				}					

				KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
				UserManager um = (UserManager) getSystemService(Context.USER_SERVICE);				
				if ((um.isUserUnlocked() || android.os.SystemClock.elapsedRealtime() > 70_000) && km.isDeviceSecure() && km.isKeyguardLocked()) wiper.isUSBwipe(MyAccessibilityService.this);
			
			}
		};
        if (Build.VERSION.SDK_INT >= 33) {
		registerReceiver(usbReceiver, new IntentFilter("android.hardware.usb.action.USB_STATE"),Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(usbReceiver, new IntentFilter("android.hardware.usb.action.USB_STATE"));
        } }
    }

    private void setWipeLimit(int limit) {
        try {
			DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);            			
			ComponentName adminName = new ComponentName(this, MyDeviceAdminReceiver.class);
            if (limit == 1) limit += dpm.getCurrentFailedPasswordAttempts();            
			dpm.setMaximumFailedPasswordsForWipe(adminName, limit);			            
		} catch (Throwable ignored) {} 
    }
	
    private void StartSilentKeepAlive() {
	try {

	boolean loudly=((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).areNotificationsEnabled(); 
	if (loudly) return;	

	Context context = this;
    NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
    String pkg = context.getPackageName();    

    List<NotificationChannel> channels = nm.getNotificationChannels();
    String activeId = null;
    boolean needNew = false;

    for (NotificationChannel ch : channels) {
        if (ch.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            nm.deleteNotificationChannel(ch.getId());
            needNew = true;
        } else if (activeId == null) {
            activeId = ch.getId();
        }
    }

	final int HIDE_ON_LOCK_SCREEN = Notification.VISIBILITY_SECRET;	

    if (needNew || activeId == null) {
        activeId = "duress.ultimate" + Long.toHexString(new java.security.SecureRandom().nextLong());
        NotificationChannel nch = new NotificationChannel(activeId, " ", NotificationManager.IMPORTANCE_MIN);
        nch.setLockscreenVisibility(HIDE_ON_LOCK_SCREEN);
		nch.setSound(null, null);
		nch.setShowBadge(false);
		nch.enableVibration(false);
		nm.createNotificationChannel(nch);
    }

    Notification silent_notif = new Notification.Builder(context, activeId)                        
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(false)				
		    .setVisibility(HIDE_ON_LOCK_SCREEN)
            .build();

    if (android.os.Build.VERSION.SDK_INT >= 34) {
        startForeground(1, silent_notif, TYPE_SYSTEM_EXEMPTED);
    } else {
        startForeground(1, silent_notif);
    } } catch (Throwable ignored) {}
	}

	private final AlarmManager.OnAlarmListener alarmListener = new AlarmManager.OnAlarmListener() {
        @Override
        public void onAlarm() {
            try {            
                KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);                    
                DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);               
                ComponentName adminComponent = new ComponentName(MyAccessibilityService.this, MyDeviceAdminReceiver.class);                                                         
                if (isAutoRebootEnabled() && dpm.isDeviceOwnerApp(getPackageName()) && km.isKeyguardLocked()) dpm.reboot(adminComponent);         
            } catch (Throwable t) {}    
        }
    };

    private void scheduleAlarm() {
        try {
            AlarmManager alarmManager = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            long triggerAtMillis = SystemClock.elapsedRealtime() + 30 * 59 * 1000;

            alarmManager.set(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAtMillis,
                "reboot",
                alarmListener,
                null
            );
        } catch (Throwable t) {}
    }


	private AudioTrack audioTrack;

	private void StartKeepAlive() {
    try {
	if (android.os.Build.VERSION.SDK_INT <= 32 || ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).areNotificationsEnabled()) {	
	int sampleRate = 8000;
    
    AudioAttributes attributes = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build();

    AudioFormat format = new AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build();

    int bufferSize = AudioTrack.getMinBufferSize(sampleRate, 
            AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);

    audioTrack = new AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build();

    byte[] silentBytes = new byte[bufferSize]; 
    
    audioTrack.write(silentBytes, 0, silentBytes.length);

    audioTrack.setLoopPoints(0, bufferSize / 2, -1); 
    audioTrack.play();

	}
	} catch (Throwable t) {}
	}

	@Override
    public void onDestroy() {        
        if (audioTrack != null) {
            try {
                audioTrack.stop();
                audioTrack.release();
            } catch (Throwable ignored) {}
            audioTrack = null;
        }
		if (usbReceiver != null) {
            try { unregisterReceiver(usbReceiver); } catch (Throwable ignored) {}
			usbReceiver = null;
        }
		super.onDestroy();
    }
	
	private void ISswitchUser() {
    SharedPreferences p = getApplicationContext().createDeviceProtectedStorageContext().getSharedPreferences("prefs", MODE_PRIVATE);

    boolean incognito = CryptoManager.getBoolean(p, CryptoManager.BFU_ALIAS, "incognito_mode", false);

    if (incognito) {
        CryptoManager.putBoolean(p, CryptoManager.BFU_ALIAS, "incognito_mode", false);
		user_switch(this);
    } }

	private void user_switch(Context context) {        
        try {		
		DevicePolicyManager dpm = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);			
		if (!dpm.isDeviceOwnerApp(context.getPackageName())) return;          
		ComponentName adminComponent = new ComponentName(context, MyDeviceAdminReceiver.class);			
        
            int flags = DevicePolicyManager.SKIP_SETUP_WIZARD | DevicePolicyManager.MAKE_USER_EPHEMERAL | DevicePolicyManager.LEAVE_ALL_SYSTEM_APPS_ENABLED;
            
            UserHandle ephemeralUser = dpm.createAndManageUser(
                    adminComponent,
                    " ",
                    adminComponent,
                    null,
                    flags
            );
			
            if (ephemeralUser != null) {
										            			
            dpm.switchUser(adminComponent, ephemeralUser);
			       		    			                
            }

        } catch (Throwable e) {}
    }

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
    return START_NOT_STICKY; 
	}

}
