package com.attendance.tirth;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.print.PrintManager;
import android.view.Gravity;
import android.view.View;
import android.webkit.*;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final String HOST="tirthpatel2435-beep.github.io";
    private static final String ROOT="https://"+HOST+"/attendance/";
    private static final int PICK=1001, SAVE=1002;
    private WebView web;
    private ProgressBar progress;
    private ValueCallback<Uri[]> picker;
    private byte[] pending;
    private boolean fallbackLoaded=false;

    private boolean trusted(Uri uri) {
        if(uri==null || !"https".equals(uri.getScheme()) || !HOST.equals(uri.getHost()) || uri.getUserInfo()!=null || (uri.getPort()!=-1 && uri.getPort()!=443)) return false;
        String path=uri.getPath();
        return path!=null && (path.equals("/attendance") || path.startsWith("/attendance/"));
    }
    private boolean online(){
        ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        NetworkCapabilities c=cm.getNetworkCapabilities(cm.getActiveNetwork());
        return c!=null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        FrameLayout frame=new FrameLayout(this); frame.setBackgroundColor(Color.rgb(11,16,32));
        web=new WebView(this); web.setBackgroundColor(Color.rgb(11,16,32));
        frame.addView(web,new FrameLayout.LayoutParams(-1,-1));
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        FrameLayout.LayoutParams pp=new FrameLayout.LayoutParams(-1,5,Gravity.TOP);frame.addView(progress,pp);setContentView(frame);
        WebSettings settings=web.getSettings();
        settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest req){
                Uri u=req.getUrl(); if(trusted(u))return false;
                if(req.isForMainFrame() && "https".equals(u.getScheme())) {try{startActivity(new Intent(Intent.ACTION_VIEW,u));}catch(ActivityNotFoundException ignored){toast("No browser installed.");}}
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest req){
                Uri u=req.getUrl();
                if(!"GET".equals(req.getMethod())||!trusted(u)||online())return null;
                String path=u.getPath(); String item=path.equals("/attendance")||path.equals("/attendance/")?"index.html":path.substring("/attendance/".length());
                return bundled(item);
            }
            @Override public void onReceivedSslError(WebView w,SslErrorHandler h,SslError e){h.cancel();}
            @Override public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError e){
                if(r.isForMainFrame()&&trusted(r.getUrl())&&!fallbackLoaded&&e.getErrorCode()!=ERROR_FAILED_SSL_HANDSHAKE){
                    fallbackLoaded=true;
                    try(InputStream in=getAssets().open("site/index.html")){
                        ByteArrayOutputStream buffer=new ByteArrayOutputStream(); byte[] chunk=new byte[8192]; int n; while((n=in.read(chunk))!=-1)buffer.write(chunk,0,n); String html=new String(buffer.toByteArray(),StandardCharsets.UTF_8);
                        w.loadDataWithBaseURL(ROOT,html,"text/html","UTF-8",ROOT);
                        toast("Offline copy opened. Cloud sync resumes when connected.");
                    }catch(Exception x){toast("Could not load Attendance. Check your connection.");}
                }
            }
            @Override public void onPageFinished(WebView w,String url){
                if(!trusted(Uri.parse(url)))return;
                w.evaluateJavascript("(function(){if(window.__nativeAttendance)return;window.__nativeAttendance=true;window.print=function(){prompt('attendance:print','')};var original=HTMLAnchorElement.prototype.click;HTMLAnchorElement.prototype.click=function(){if(this.download&&this.href.startsWith('blob:')){var a=this;fetch(a.href).then(function(r){return r.text()}).then(function(t){prompt('attendance:save',JSON.stringify({name:a.download,text:t}))}).catch(function(){alert('Backup export failed')});return}return original.apply(this,arguments)}})()",null);
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView w,int p){progress.setProgress(p);progress.setVisibility(p==100?View.GONE:View.VISIBLE);}
            @Override public boolean onShowFileChooser(WebView w,ValueCallback<Uri[]> callback,FileChooserParams params){
                if(!trusted(Uri.parse(w.getUrl()==null?"":w.getUrl())))return false;
                if(picker!=null)picker.onReceiveValue(null);picker=callback;
                Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/json");
                try{startActivityForResult(i,PICK);}catch(ActivityNotFoundException ex){picker.onReceiveValue(null);picker=null;toast("File picker unavailable.");}
                return true;
            }
            @Override public boolean onJsPrompt(WebView w,String url,String message,String value,JsPromptResult result){
                if(!trusted(Uri.parse(url))||!trusted(Uri.parse(w.getUrl()==null?"":w.getUrl())))return super.onJsPrompt(w,url,message,value,result);
                if("attendance:print".equals(message)){result.confirm("");PrintManager pm=(PrintManager)getSystemService(PRINT_SERVICE);pm.print("Attendance report",w.createPrintDocumentAdapter("Attendance report"),null);return true;}
                if("attendance:save".equals(message)){
                    try{
                        if(value==null||value.length()>5_000_000||pending!=null)throw new IllegalArgumentException();
                        JSONObject data=new JSONObject(value);String name=data.optString("name","attendance-backup.json").replaceAll("[^a-zA-Z0-9._-]","_");
                        if(!name.endsWith(".json"))name="attendance-backup.json";
                        pending=data.getString("text").getBytes(StandardCharsets.UTF_8);
                        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/json");i.putExtra(Intent.EXTRA_TITLE,name);
                        startActivityForResult(i,SAVE);result.confirm("");
                    }catch(Exception ex){pending=null;result.cancel();toast("Unable to export backup.");}return true;
                }
                return super.onJsPrompt(w,url,message,value,result);
            }
        });
        web.setDownloadListener((url,ua,disposition,mime,length)->toast("Use the website backup or PDF report buttons."));
        if(state==null||web.restoreState(state)==null)web.loadUrl(ROOT);
    }
    private WebResourceResponse bundled(String item){
        String mime;switch(item){case "index.html":mime="text/html";break;case "sw.js":mime="text/javascript";break;case "icon.svg":mime="image/svg+xml";break;case "manifest.webmanifest":mime="application/manifest+json";break;default:return null;}
        try{return new WebResourceResponse(mime,"UTF-8",getAssets().open("site/"+item));}catch(Exception e){return null;}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PICK&&picker!=null){Uri[] files=result==RESULT_OK&&data!=null&&data.getData()!=null?new Uri[]{data.getData()}:null;picker.onReceiveValue(files);picker=null;}
        if(request==SAVE){byte[] bytes=pending;pending=null;if(result==RESULT_OK&&data!=null&&data.getData()!=null&&bytes!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"w")){if(out==null)throw new IllegalStateException();out.write(bytes);toast("Backup saved.");}catch(Exception ex){toast("Could not save backup.");}}}
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    @Override protected void onSaveInstanceState(Bundle out){web.saveState(out);super.onSaveInstanceState(out);}
    @Override public void onBackPressed(){if(web.canGoBack())web.goBack();else new AlertDialog.Builder(this).setMessage("Close Attendance?").setNegativeButton("Cancel",null).setPositiveButton("Close",(d,w)->finish()).show();}
    @Override protected void onDestroy(){if(picker!=null)picker.onReceiveValue(null);if(web!=null){web.stopLoading();web.destroy();}super.onDestroy();}
}
