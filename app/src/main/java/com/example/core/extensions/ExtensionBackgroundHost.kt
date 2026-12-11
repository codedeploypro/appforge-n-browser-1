package com.example.core.extensions

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.core.database.InstalledExtension
import com.example.core.security.SafeBrowsingPolicy
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class ProxyAuthCredentials(
    val username: String,
    val password: String
)

/**
 * Manages isolated headless WebView MV3 service-worker runners, bidirectional
 * chrome.runtime messaging, SharedPreferences-backed chrome.storage, WebView proxy
 * bridge, HTTP/Proxy auth handlers, and Android extension notifications.
 */
@SuppressLint("SetJavaScriptEnabled")
class ExtensionBackgroundHost(
    private val context: Context,
    private val extensionStorage: ExtensionStorage,
    private val proxyManager: ExtensionProxyManager
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val backgroundWebViews = ConcurrentHashMap<String, WebView>()
    private val activeUiWebViews = ConcurrentHashMap<String, WebView>()
    private val pendingAuthCallbacks = ConcurrentHashMap<String, (ProxyAuthCredentials?) -> Unit>()
    private val extensionsWithAuthListeners = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var snapshotExtensions: List<InstalledExtension> = emptyList()

    @Volatile
    private var snapshotPermissions: Map<String, Set<String>> = emptyMap()

    @Volatile
    private var currentTabSupplier: () -> Pair<String, String> = { "nbrowser://home" to "N Browser" }

    @Volatile
    private var openTabUrlHandler: (String) -> Unit = {}

    @Volatile
    private var assetInterceptor: ((InstalledExtension, String) -> WebResourceResponse?)? = null

    @Volatile
    private var i18nMessagesLoader: ((InstalledExtension) -> Map<String, String>)? = null

    @Volatile
    private var extensionsDirResolver: ((String) -> File?)? = null

    fun configureCallbacks(
        currentTabSupplier: () -> Pair<String, String>,
        onOpenTabUrl: (String) -> Unit,
        assetInterceptor: (InstalledExtension, String) -> WebResourceResponse?,
        i18nMessagesLoader: (InstalledExtension) -> Map<String, String>,
        extensionsDirResolver: (String) -> File?
    ) {
        this.currentTabSupplier = currentTabSupplier
        this.openTabUrlHandler = onOpenTabUrl
        this.assetInterceptor = assetInterceptor
        this.i18nMessagesLoader = i18nMessagesLoader
        this.extensionsDirResolver = extensionsDirResolver
    }

    fun syncActiveWorkers(
        allExtensions: List<InstalledExtension>,
        enabledPairs: List<Pair<InstalledExtension, ExtensionManifest>>,
        grantedPermissionsByExt: Map<String, Set<String>>
    ) {
        snapshotExtensions = allExtensions
        snapshotPermissions = grantedPermissionsByExt

        val desiredWorkerIds = enabledPairs.mapNotNull { (ext, manifest) ->
            val sw = manifest.background?.serviceWorker?.trim().orEmpty()
            val dir = extensionsDirResolver?.invoke(ext.id)
            if (sw.isNotBlank() && dir != null && File(dir, sw.trimStart('/')).isFile) {
                ext to manifest
            } else {
                null
            }
        }
        val desiredIdSet = desiredWorkerIds.map { it.first.id }.toSet()

        // Stop workers for disabled or removed extensions
        val toStop = backgroundWebViews.keys.filter { it !in desiredIdSet }
        toStop.forEach { stopWorker(it) }

        // Start missing background workers on the main thread
        if (desiredWorkerIds.isNotEmpty()) {
            runOnMainThread {
                desiredWorkerIds.forEach { (ext, manifest) ->
                    if (!backgroundWebViews.containsKey(ext.id)) {
                        runCatching { startWorkerWebView(ext, manifest) }
                    }
                }
            }
        }
    }

    fun stopWorker(extensionId: String) {
        extensionsWithAuthListeners.remove(extensionId)
        proxyManager.clearForExtension(extensionId)
        runOnMainThread {
            backgroundWebViews.remove(extensionId)?.let { wv ->
                runCatching {
                    wv.stopLoading()
                    wv.destroy()
                }
            }
        }
    }

    fun attachBridgeToUiWebView(webView: WebView, extension: InstalledExtension) {
        activeUiWebViews[extension.id] = webView
        webView.addJavascriptInterface(
            ExtensionJsBridge(extension = extension, isBackgroundContext = false),
            JS_BRIDGE_NAME
        )
    }

    fun detachUiWebView(extensionId: String, webView: WebView) {
        activeUiWebViews.remove(extensionId, webView)
    }

    fun buildExtensionRuntimeHeaderScript(
        extension: InstalledExtension,
        manifest: ExtensionManifest,
        isBackgroundContext: Boolean
    ): String {
        val manifestQuoted = JSONObject.quote(extension.manifestJson)
        val extIdQuoted = JSONObject.quote(extension.id)
        val nameQuoted = JSONObject.quote(manifest.name)
        val versionQuoted = JSONObject.quote(manifest.version)
        val grantedPermsJson = JSONArray(snapshotPermissions[extension.id]?.toList().orEmpty()).toString()
        val i18nMap = i18nMessagesLoader?.invoke(extension).orEmpty()
        val i18nJson = JSONObject(i18nMap).toString()

        return """
            (function() {
              if (typeof window !== 'undefined' && typeof window.self === 'undefined') { window.self = window; }
              var __extId = $extIdQuoted;
              var __isBg = $isBackgroundContext;
              var __bridge = window.$JS_BRIDGE_NAME || null;
              var __i18nMap = $i18nJson;
              var __grantedPerms = $grantedPermsJson;
              var __msgListeners = [];
              var __installedListeners = [];
              var __startupListeners = [];
              var __storageChangedListeners = [];
              var __proxyChangeListeners = [];
              var __proxyErrorListeners = [];
              var __authRequiredListeners = [];
              var __beforeRequestListeners = [];
              var __alarmListeners = [];
              var __activeAlarms = {};
              var __pendingMsgs = {};
              var __reqCounter = 0;

              function makeEvent(list, onAdd) {
                return {
                  addListener: function(fn) {
                    if (typeof fn === 'function' && list.indexOf(fn) === -1) {
                      list.push(fn);
                      if (typeof onAdd === 'function') onAdd(fn);
                    }
                  },
                  removeListener: function(fn) {
                    var idx = list.indexOf(fn);
                    if (idx !== -1) list.splice(idx, 1);
                  },
                  hasListener: function(fn) { return list.indexOf(fn) !== -1; }
                };
              }

              function safeCall(cb, arg, errMsg) {
                if (errMsg) {
                  __chrome.runtime.lastError = { message: errMsg };
                } else {
                  delete __chrome.runtime.lastError;
                }
                if (typeof cb === 'function') {
                  try { cb(arg); } catch(e) { console.warn('MV3 callback error:', e); }
                }
              }

              window.__nbResolveRuntimeMessage = function(reqId, replyJson, errMsg) {
                var pending = __pendingMsgs[reqId];
                if (!pending) return;
                delete __pendingMsgs[reqId];
                var parsed = undefined;
                if (replyJson !== undefined && replyJson !== null && replyJson !== 'undefined') {
                  try { parsed = JSON.parse(replyJson); } catch(e) { parsed = replyJson; }
                }
                if (errMsg) {
                  __chrome.runtime.lastError = { message: errMsg };
                  if (typeof pending.cb === 'function') pending.cb(undefined);
                  pending.reject(new Error(errMsg));
                } else {
                  delete __chrome.runtime.lastError;
                  if (typeof pending.cb === 'function') pending.cb(parsed);
                  pending.resolve(parsed);
                }
              };

              window.__nbDispatchRuntimeMessage = function(reqId, senderCtx, msgJson) {
                var msg = {};
                try { msg = JSON.parse(msgJson); } catch(e) { msg = msgJson; }
                var sender = { id: __extId, url: 'https://${ExtensionRuntime.EXTENSION_VIRTUAL_HOST}/' + __extId + '/' };
                var responded = false;
                var keepAsync = false;
                function sendResponse(reply) {
                  if (responded) return;
                  responded = true;
                  if (__bridge) {
                    var payload = (reply === undefined) ? 'null' : JSON.stringify(reply);
                    __bridge.postMessageReply(reqId, __isBg, payload);
                  }
                }
                for (var i = 0; i < __msgListeners.length; i++) {
                  try {
                    var res = __msgListeners[i](msg, sender, sendResponse);
                    if (res === true) keepAsync = true;
                    else if (res && typeof res.then === 'function') {
                      keepAsync = true;
                      res.then(function(v){ sendResponse(v); }, function(){ sendResponse(null); });
                    }
                  } catch(e) {
                    console.warn('MV3 onMessage listener error:', e);
                  }
                }
                if (!responded && !keepAsync) {
                  sendResponse(undefined);
                }
              };

              window.__nbDispatchAuthRequired = function(reqId, detailsJson) {
                var details = {};
                try { details = JSON.parse(detailsJson); } catch(e) {}
                var resolved = false;
                function finish(creds) {
                  if (resolved) return;
                  resolved = true;
                  var user = (creds && creds.authCredentials && creds.authCredentials.username) ? String(creds.authCredentials.username) : '';
                  var pass = (creds && creds.authCredentials && creds.authCredentials.password) ? String(creds.authCredentials.password) : '';
                  if (__bridge) __bridge.postAuthResult(reqId, user, pass);
                }
                if (__authRequiredListeners.length === 0) { finish(null); return; }
                for (var i = 0; i < __authRequiredListeners.length; i++) {
                  try {
                    var res = __authRequiredListeners[i](details, finish);
                    if (res && res.authCredentials) { finish(res); return; }
                    if (res && typeof res.then === 'function') {
                      res.then(finish, function(){ finish(null); });
                      return;
                    }
                  } catch(e) {
                    console.warn('onAuthRequired error:', e);
                  }
                }
                setTimeout(function(){ finish(null); }, 2200);
              };

              window.__nbDispatchBeforeRequest = function(detailsJson) {
                if (__beforeRequestListeners.length === 0) return;
                var details = {};
                try { details = JSON.parse(detailsJson); } catch(e) {}
                __beforeRequestListeners.forEach(function(fn) {
                  try { fn(details); } catch(_) {}
                });
              };

              var __chrome = window.chrome || {};
              __chrome.runtime = {
                id: __extId,
                getManifest: function() {
                  try { return JSON.parse($manifestQuoted); }
                  catch(e) { return { name: $nameQuoted, version: $versionQuoted, manifest_version: 3 }; }
                },
                getURL: function(p) {
                  return 'https://${ExtensionRuntime.EXTENSION_VIRTUAL_HOST}/' + __extId + '/' + String(p || '').replace(/^\/+/, '');
                },
                sendMessage: function() {
                  var args = Array.prototype.slice.call(arguments);
                  var cb = (typeof args[args.length - 1] === 'function') ? args.pop() : null;
                  var msg = (typeof args[0] === 'string' && args.length > 1) ? args[1] : args[0];
                  var reqId = 'm_' + (++__reqCounter) + '_' + Date.now();
                  return new Promise(function(resolve, reject) {
                    __pendingMsgs[reqId] = { cb: cb, resolve: resolve, reject: reject };
                    if (__bridge) {
                      __bridge.postRuntimeMessage(reqId, __isBg, JSON.stringify(msg === undefined ? null : msg));
                    } else {
                      window.__nbResolveRuntimeMessage(reqId, 'null', null);
                    }
                  });
                },
                onMessage: makeEvent(__msgListeners),
                onInstalled: makeEvent(__installedListeners),
                onStartup: makeEvent(__startupListeners),
                openOptionsPage: function(cb) {
                  if (typeof cb === 'function') cb();
                  return Promise.resolve();
                },
                getPlatformInfo: function(cb) {
                  var info = { os: 'android', arch: 'arm', nacl_arch: 'arm' };
                  safeCall(cb, info);
                  return Promise.resolve(info);
                }
              };

              function makeStorageArea() {
                return {
                  get: function(keys, cb) {
                    var keySpec = (keys === undefined || keys === null) ? null : keys;
                    var raw = __bridge ? __bridge.storageGet(JSON.stringify(keySpec)) : '{}';
                    var res = {};
                    try { res = JSON.parse(raw); } catch(e) {}
                    if (keySpec && typeof keySpec === 'object' && !Array.isArray(keySpec)) {
                      Object.keys(keySpec).forEach(function(k) {
                        if (!(k in res)) res[k] = keySpec[k];
                      });
                    }
                    safeCall(cb, res);
                    return Promise.resolve(res);
                  },
                  set: function(items, cb) {
                    if (items && typeof items === 'object' && __bridge) {
                      __bridge.storageSet(JSON.stringify(items));
                    }
                    safeCall(cb, undefined);
                    return Promise.resolve();
                  },
                  remove: function(keys, cb) {
                    var list = Array.isArray(keys) ? keys : [keys];
                    if (__bridge) __bridge.storageRemove(JSON.stringify(list));
                    safeCall(cb, undefined);
                    return Promise.resolve();
                  },
                  clear: function(cb) {
                    if (__bridge) __bridge.storageClear();
                    safeCall(cb, undefined);
                    return Promise.resolve();
                  },
                  getBytesInUse: function(keys, cb) {
                    safeCall(cb, 0);
                    return Promise.resolve(0);
                  }
                };
              }

              __chrome.storage = {
                local: makeStorageArea(),
                sync: makeStorageArea(),
                session: makeStorageArea(),
                onChanged: makeEvent(__storageChangedListeners)
              };

              __chrome.proxy = {
                settings: {
                  set: function(details, cb) {
                    var val = (details && details.value) ? details.value : (details || {});
                    var pacDirective = '';
                    if (val.mode === 'pac_script' && val.pacScript && val.pacScript.data) {
                      try {
                        var __pacFn = new Function(String(val.pacScript.data) + '; return typeof FindProxyForURL === "function" ? FindProxyForURL("https://www.google.com/", "www.google.com") : "";');
                        pacDirective = String(__pacFn() || '');
                      } catch(e) {
                        pacDirective = String(val.pacScript.data);
                      }
                    }
                    var err = __bridge ? __bridge.setProxySettings(JSON.stringify({ value: val }), pacDirective) : 'Bridge unavailable';
                    if (!err) {
                      __proxyChangeListeners.forEach(function(fn) { try { fn({ value: val, levelOfControl: 'controlled_by_this_extension' }); } catch(_){} });
                    }
                    safeCall(cb, undefined, err || null);
                    return err ? Promise.reject(new Error(err)) : Promise.resolve();
                  },
                  get: function(details, cb) {
                    var raw = __bridge ? __bridge.getProxySettings() : '{"value":{"mode":"system"}}';
                    var parsed = { value: { mode: 'system' } };
                    try { parsed = JSON.parse(raw); } catch(e) {}
                    safeCall(cb, parsed);
                    return Promise.resolve(parsed);
                  },
                  clear: function(details, cb) {
                    if (__bridge) __bridge.clearProxySettings();
                    __proxyChangeListeners.forEach(function(fn) { try { fn({ value: { mode: 'system' }, levelOfControl: 'controllable_by_this_extension' }); } catch(_){} });
                    safeCall(cb, undefined);
                    return Promise.resolve();
                  },
                  onChange: makeEvent(__proxyChangeListeners)
                },
                onProxyError: makeEvent(__proxyErrorListeners)
              };

              __chrome.webRequest = {
                onAuthRequired: makeEvent(__authRequiredListeners, function() {
                  if (__bridge) __bridge.setAuthListenerActive(true);
                }),
                onBeforeRequest: makeEvent(__beforeRequestListeners),
                onBeforeSendHeaders: makeEvent([]),
                onHeadersReceived: makeEvent([]),
                onCompleted: makeEvent([]),
                onErrorOccurred: makeEvent([])
              };

              __chrome.notifications = {
                create: function() {
                  var args = Array.prototype.slice.call(arguments);
                  var cb = (typeof args[args.length - 1] === 'function') ? args.pop() : null;
                  var id = (typeof args[0] === 'string') ? args[0] : '';
                  var opts = (typeof args[0] === 'object') ? args[0] : (args[1] || {});
                  var title = opts.title || $nameQuoted;
                  var message = opts.message || '';
                  var outId = __bridge ? __bridge.createNotification(id, String(title), String(message)) : (id || 'notif_1');
                  safeCall(cb, outId);
                  return Promise.resolve(outId);
                },
                clear: function(id, cb) {
                  if (__bridge) __bridge.clearNotification(String(id || ''));
                  safeCall(cb, true);
                  return Promise.resolve(true);
                },
                update: function(id, opts, cb) {
                  if (__bridge && opts) __bridge.createNotification(String(id || ''), String(opts.title || $nameQuoted), String(opts.message || ''));
                  safeCall(cb, true);
                  return Promise.resolve(true);
                },
                onClicked: makeEvent([]),
                onClosed: makeEvent([])
              };

              __chrome.management = {
                getAll: function(cb) {
                  var raw = __bridge ? __bridge.managementGetAll() : '[]';
                  var list = [];
                  try { list = JSON.parse(raw); } catch(e) {}
                  safeCall(cb, list);
                  return Promise.resolve(list);
                },
                getSelf: function(cb) {
                  var raw = __bridge ? __bridge.managementGetSelf() : '{}';
                  var info = {};
                  try { info = JSON.parse(raw); } catch(e) {}
                  safeCall(cb, info);
                  return Promise.resolve(info);
                },
                get: function(id, cb) {
                  var raw = __bridge ? __bridge.managementGetAll() : '[]';
                  var found = null;
                  try {
                    var list = JSON.parse(raw);
                    found = list.filter(function(item){ return item.id === id; })[0] || null;
                  } catch(e) {}
                  safeCall(cb, found);
                  return Promise.resolve(found);
                }
              };

              __chrome.tabs = {
                query: function(queryInfo, cb) {
                  var raw = __bridge ? __bridge.tabsQueryActive() : '[]';
                  var tabs = [];
                  try { tabs = JSON.parse(raw); } catch(e) {}
                  safeCall(cb, tabs);
                  return Promise.resolve(tabs);
                },
                create: function(props, cb) {
                  var url = (props && props.url) ? String(props.url) : '';
                  if (url && __bridge) __bridge.tabsOpenUrl(url);
                  var tab = { id: 2, active: true, url: url, title: '' };
                  safeCall(cb, tab);
                  return Promise.resolve(tab);
                },
                update: function() {
                  var args = Array.prototype.slice.call(arguments);
                  var cb = (typeof args[args.length - 1] === 'function') ? args.pop() : null;
                  var props = (typeof args[0] === 'object') ? args[0] : (args[1] || {});
                  var url = (props && props.url) ? String(props.url) : '';
                  if (url && __bridge) __bridge.tabsOpenUrl(url);
                  var tab = { id: 1, active: true, url: url };
                  safeCall(cb, tab);
                  return Promise.resolve(tab);
                },
                sendMessage: function(tabId, msg, cb) {
                  safeCall(cb, undefined);
                  return Promise.resolve(undefined);
                },
                onUpdated: makeEvent([]),
                onActivated: makeEvent([])
              };

              __chrome.alarms = {
                create: function(name, info) {
                  var alarmName = (typeof name === 'string') ? name : '';
                  var delayMs = ((info && info.delayInMinutes) || (info && info.periodInMinutes) || 1) * 60000;
                  if (__activeAlarms[alarmName]) clearTimeout(__activeAlarms[alarmName]);
                  __activeAlarms[alarmName] = setTimeout(function() {
                    __alarmListeners.forEach(function(fn) { try { fn({ name: alarmName, scheduledTime: Date.now() }); } catch(_){} });
                  }, Math.max(1000, Math.min(delayMs, 3600000)));
                },
                clear: function(name, cb) {
                  if (__activeAlarms[name]) { clearTimeout(__activeAlarms[name]); delete __activeAlarms[name]; }
                  safeCall(cb, true);
                  return Promise.resolve(true);
                },
                clearAll: function(cb) {
                  Object.keys(__activeAlarms).forEach(function(k){ clearTimeout(__activeAlarms[k]); });
                  __activeAlarms = {};
                  safeCall(cb, true);
                  return Promise.resolve(true);
                },
                get: function(name, cb) { safeCall(cb, __activeAlarms[name] ? { name: name } : undefined); return Promise.resolve(undefined); },
                getAll: function(cb) { safeCall(cb, Object.keys(__activeAlarms).map(function(n){ return { name: n }; })); return Promise.resolve([]); },
                onAlarm: makeEvent(__alarmListeners)
              };

              __chrome.action = {
                setBadgeText: function(d, cb) { safeCall(cb, undefined); return Promise.resolve(); },
                setBadgeBackgroundColor: function(d, cb) { safeCall(cb, undefined); return Promise.resolve(); },
                setTitle: function(d, cb) { safeCall(cb, undefined); return Promise.resolve(); },
                setIcon: function(d, cb) { safeCall(cb, undefined); return Promise.resolve(); },
                onClicked: makeEvent([])
              };
              __chrome.browserAction = __chrome.action;

              __chrome.permissions = {
                getAll: function(cb) {
                  var res = { permissions: __grantedPerms.slice(), origins: ['*://*/*'] };
                  safeCall(cb, res);
                  return Promise.resolve(res);
                },
                contains: function(req, cb) {
                  var requested = (req && req.permissions) ? req.permissions : [];
                  var ok = requested.every(function(p){ return __grantedPerms.indexOf(p) !== -1; });
                  safeCall(cb, ok);
                  return Promise.resolve(ok);
                },
                request: function(req, cb) {
                  var requested = (req && req.permissions) ? req.permissions : [];
                  var ok = requested.every(function(p){ return __grantedPerms.indexOf(p) !== -1; });
                  safeCall(cb, ok);
                  return Promise.resolve(ok);
                }
              };

              __chrome.i18n = {
                getMessage: function(key, subs) {
                  var k = String(key || '').toLowerCase();
                  var msg = __i18nMap[k] || '';
                  return msg || String(key || '');
                },
                getUILanguage: function() { return 'en-US'; }
              };

              window.importScripts = function() {
                for (var i = 0; i < arguments.length; i++) {
                  try {
                    var scriptUrl = __chrome.runtime.getURL(arguments[i]);
                    var xhr = new XMLHttpRequest();
                    xhr.open('GET', scriptUrl, false);
                    xhr.send(null);
                    if (xhr.status >= 200 && xhr.status < 300) {
                      (0, eval)(xhr.responseText);
                    }
                  } catch (e) {
                    console.warn('importScripts error for', arguments[i], e);
                  }
                }
              };

              window.chrome = __chrome;
              if (__isBg) {
                setTimeout(function() {
                  __installedListeners.forEach(function(fn) { try { fn({ reason: 'install' }); } catch(_){} });
                  __startupListeners.forEach(function(fn) { try { fn(); } catch(_){} });
                }, 80);
              }
            })();
        """.trimIndent()
    }

    fun requestAuthCredentials(
        host: String,
        realm: String,
        port: Int,
        isProxy: Boolean,
        callback: (ProxyAuthCredentials?) -> Unit
    ) {
        val candidateId = extensionsWithAuthListeners.firstOrNull { id ->
            val perms = snapshotPermissions[id].orEmpty()
            "webRequest" in perms && ("webRequestAuthProvider" in perms || "proxy" in perms)
        }
        val worker = candidateId?.let { backgroundWebViews[it] }
        if (candidateId == null || worker == null) {
            callback(null)
            return
        }

        val reqId = "auth_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val completed = AtomicBoolean(false)
        pendingAuthCallbacks[reqId] = { creds ->
            if (completed.compareAndSet(false, true)) {
                callback(creds)
            }
        }

        val details = JSONObject().apply {
            put("isProxy", isProxy)
            put("realm", realm)
            put("scheme", "basic")
            put("url", "https://$host/")
            put("challenger", JSONObject().apply {
                put("host", host)
                put("port", if (port > 0) port else 443)
            })
        }

        runOnMainThread {
            worker.evaluateJavascript(
                "window.__nbDispatchAuthRequired(${JSONObject.quote(reqId)}, ${JSONObject.quote(details.toString())});",
                null
            )
        }

        mainHandler.postDelayed({
            pendingAuthCallbacks.remove(reqId)?.invoke(null)
        }, 2500L)
    }

    fun notifyBeforeRequest(url: String, method: String = "GET") {
        if (backgroundWebViews.isEmpty()) return
        val detailsJson = JSONObject().apply {
            put("url", url)
            put("method", method)
            put("type", "xmlhttprequest")
            put("timeStamp", System.currentTimeMillis().toDouble())
        }.toString()
        val quoted = JSONObject.quote(detailsJson)
        backgroundWebViews.forEach { (extId, webView) ->
            if ("webRequest" in snapshotPermissions[extId].orEmpty()) {
                runOnMainThread {
                    webView.evaluateJavascript("window.__nbDispatchBeforeRequest($quoted);", null)
                }
            }
        }
    }

    private fun startWorkerWebView(ext: InstalledExtension, manifest: ExtensionManifest) {
        val swPath = manifest.background?.serviceWorker?.trim()?.trimStart('/').orEmpty()
        if (swPath.isEmpty()) return
        val isModule = manifest.background?.type.equals("module", ignoreCase = true)
        val runnerUrl = "https://${ExtensionRuntime.EXTENSION_VIRTUAL_HOST}/${ext.id}/__nb_bg_runner.html"
        val headerJs = buildExtensionRuntimeHeaderScript(ext, manifest, isBackgroundContext = true)
        val swScriptUrl = "https://${ExtensionRuntime.EXTENSION_VIRTUAL_HOST}/${ext.id}/$swPath"
        val scriptTag = if (isModule) {
            """<script type="module" src="$swScriptUrl"></script>"""
        } else {
            """<script src="$swScriptUrl"></script>"""
        }
        val runnerHtml = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8" />
              <script>$headerJs</script>
            </head>
            <body>
              $scriptTag
            </body>
            </html>
        """.trimIndent()

        val webView = WebView(appContext).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            addJavascriptInterface(
                ExtensionJsBridge(extension = ext, isBackgroundContext = true),
                JS_BRIDGE_NAME
            )
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val reqUrl = request?.url?.toString() ?: return null
                    if (reqUrl == runnerUrl) {
                        return WebResourceResponse(
                            "text/html",
                            "utf-8",
                            ByteArrayInputStream(runnerHtml.toByteArray(StandardCharsets.UTF_8))
                        )
                    }
                    val uri = request.url
                    if (uri?.host.equals(ExtensionRuntime.EXTENSION_VIRTUAL_HOST, ignoreCase = true)) {
                        return assetInterceptor?.invoke(ext, reqUrl)
                    }
                    val scheme = uri?.scheme?.lowercase().orEmpty()
                    if (scheme != "https" || !SafeBrowsingPolicy.evaluateUrl(reqUrl, true).isSafe) {
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    return null
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    return request?.url?.host != ExtensionRuntime.EXTENSION_VIRTUAL_HOST
                }
            }
            loadUrl(runnerUrl)
        }
        backgroundWebViews[ext.id] = webView
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val existing = manager.getNotificationChannel(EXT_NOTIFICATION_CHANNEL_ID)
            if (existing == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        EXT_NOTIFICATION_CHANNEL_ID,
                        "Browser Extensions",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Notifications posted by installed Manifest V3 extensions"
                    }
                )
            }
        }
    }

    private fun runOnMainThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    inner class ExtensionJsBridge(
        private val extension: InstalledExtension,
        private val isBackgroundContext: Boolean
    ) {
        private fun hasPerm(permission: String): Boolean =
            permission in snapshotPermissions[extension.id].orEmpty()

        @JavascriptInterface
        fun storageGet(keysJson: String): String {
            val allMap = extensionStorage.getAllForExtension(extension.id)
            if (keysJson == "null" || keysJson.isBlank()) {
                val out = JSONObject()
                allMap.forEach { (k, rawVal) ->
                    out.put(k, parseStoredJsonValue(rawVal))
                }
                return out.toString()
            }
            val requestedKeys = mutableListOf<String>()
            runCatching {
                when {
                    keysJson.startsWith("[") -> {
                        val arr = JSONArray(keysJson)
                        for (i in 0 until arr.length()) requestedKeys += arr.optString(i)
                    }
                    keysJson.startsWith("{") -> {
                        val obj = JSONObject(keysJson)
                        val it = obj.keys()
                        while (it.hasNext()) requestedKeys += it.next()
                    }
                    else -> {
                        val single = org.json.JSONTokener(keysJson).nextValue()?.toString().orEmpty()
                        if (single.isNotBlank()) requestedKeys += single
                    }
                }
            }
            val result = JSONObject()
            requestedKeys.forEach { k ->
                val raw = allMap[k]
                if (raw != null) result.put(k, parseStoredJsonValue(raw))
            }
            return result.toString()
        }

        @JavascriptInterface
        fun storageSet(itemsJson: String) {
            runCatching {
                val obj = JSONObject(itemsJson)
                val it = obj.keys()
                while (it.hasNext()) {
                    val key = it.next()
                    val v = obj.get(key)
                    extensionStorage.set(extension.id, key, JSONObject.wrap(v)?.let { wrapped ->
                        if (wrapped is String) JSONObject.quote(wrapped) else wrapped.toString()
                    } ?: "null")
                }
            }
        }

        @JavascriptInterface
        fun storageRemove(keysJson: String) {
            runCatching {
                val arr = JSONArray(keysJson)
                for (i in 0 until arr.length()) {
                    extensionStorage.remove(extension.id, arr.optString(i))
                }
            }
        }

        @JavascriptInterface
        fun storageClear() {
            extensionStorage.clearForExtension(extension.id)
        }

        @JavascriptInterface
        fun postRuntimeMessage(reqId: String, fromBackground: Boolean, msgJson: String) {
            val targetWebView = if (fromBackground) {
                activeUiWebViews[extension.id]
            } else {
                backgroundWebViews[extension.id]
            }
            if (targetWebView == null) {
                val callerWebView = if (fromBackground) backgroundWebViews[extension.id] else activeUiWebViews[extension.id]
                val note = if (fromBackground) {
                    "Extension popup is not open"
                } else {
                    "Background service worker unavailable"
                }
                callerWebView?.let { wv ->
                    runOnMainThread {
                        wv.evaluateJavascript(
                            "window.__nbResolveRuntimeMessage(${JSONObject.quote(reqId)}, undefined, ${JSONObject.quote(note)});",
                            null
                        )
                    }
                }
                return
            }
            runOnMainThread {
                targetWebView.evaluateJavascript(
                    "window.__nbDispatchRuntimeMessage(${JSONObject.quote(reqId)}, ${JSONObject.quote(extension.id)}, ${JSONObject.quote(msgJson)});",
                    null
                )
            }
        }

        @JavascriptInterface
        fun postMessageReply(reqId: String, repliedByBackground: Boolean, replyJson: String) {
            val callerWebView = if (repliedByBackground) {
                activeUiWebViews[extension.id]
            } else {
                backgroundWebViews[extension.id]
            }
            callerWebView?.let { wv ->
                runOnMainThread {
                    wv.evaluateJavascript(
                        "window.__nbResolveRuntimeMessage(${JSONObject.quote(reqId)}, ${JSONObject.quote(replyJson)}, null);",
                        null
                    )
                }
            }
        }

        @JavascriptInterface
        fun setProxySettings(configJson: String, resolvedPacDirective: String): String {
            if (!hasPerm("proxy")) {
                return "Permission 'proxy' is disabled for ${extension.name}. Grant it in Extension Center > Permissions."
            }
            val result = proxyManager.applyChromeProxySettings(
                extensionId = extension.id,
                extensionName = extension.name,
                configJson = configJson,
                resolvedPacDirective = resolvedPacDirective.takeIf { it.isNotBlank() }
            )
            return result.exceptionOrNull()?.localizedMessage ?: ""
        }

        @JavascriptInterface
        fun getProxySettings(): String = proxyManager.getSettingsJson(extension.id)

        @JavascriptInterface
        fun clearProxySettings() {
            proxyManager.clearForExtension(extension.id)
        }

        @JavascriptInterface
        fun setAuthListenerActive(active: Boolean) {
            if (active && isBackgroundContext) {
                extensionsWithAuthListeners.add(extension.id)
            }
        }

        @JavascriptInterface
        fun postAuthResult(reqId: String, username: String, password: String) {
            val creds = if (username.isNotEmpty() || password.isNotEmpty()) {
                ProxyAuthCredentials(username, password)
            } else {
                null
            }
            pendingAuthCallbacks.remove(reqId)?.invoke(creds)
        }

        @JavascriptInterface
        fun createNotification(notifId: String, title: String, message: String): String {
            val finalId = notifId.ifBlank { "nb_ext_${System.currentTimeMillis()}" }
            if (!hasPerm("notifications")) return finalId
            val canPost = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!canPost) return finalId

            ensureNotificationChannel()
            val notif = NotificationCompat.Builder(appContext, EXT_NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title.ifBlank { extension.name })
                .setContentText(message)
                .setAutoCancel(true)
                .build()
            runCatching {
                NotificationManagerCompat.from(appContext).notify(finalId.hashCode(), notif)
            }
            return finalId
        }

        @JavascriptInterface
        fun clearNotification(notifId: String) {
            if (notifId.isBlank()) return
            runCatching {
                NotificationManagerCompat.from(appContext).cancel(notifId.hashCode())
            }
        }

        @JavascriptInterface
        fun managementGetAll(): String {
            if (!hasPerm("management")) return "[]"
            val arr = JSONArray()
            snapshotExtensions.forEach { ext ->
                arr.put(extensionToManagementJson(ext))
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun managementGetSelf(): String = extensionToManagementJson(extension).toString()

        @JavascriptInterface
        fun tabsQueryActive(): String {
            val (url, title) = currentTabSupplier()
            return JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 1)
                    put("index", 0)
                    put("windowId", 1)
                    put("active", true)
                    put("highlighted", true)
                    put("url", url)
                    put("title", title)
                })
            }.toString()
        }

        @JavascriptInterface
        fun tabsOpenUrl(url: String) {
            if (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)) {
                runOnMainThread { openTabUrlHandler(url) }
            }
        }

        private fun extensionToManagementJson(ext: InstalledExtension): JSONObject = JSONObject().apply {
            put("id", ext.id)
            put("name", ext.name)
            put("shortName", ext.name.take(24))
            put("version", ext.version)
            put("description", ext.description)
            put("enabled", ext.enabled)
            put("type", "extension")
            put("installType", "normal")
            put("mayDisable", true)
            put("permissions", JSONArray(snapshotPermissions[ext.id]?.toList().orEmpty()))
        }

        private fun parseStoredJsonValue(raw: String): Any? {
            return runCatching { org.json.JSONTokener(raw).nextValue() }.getOrDefault(raw)
        }
    }

    companion object {
        const val JS_BRIDGE_NAME = "NBrowserExtBridge"
        private const val EXT_NOTIFICATION_CHANNEL_ID = "nbrowser_extensions"
    }
}
