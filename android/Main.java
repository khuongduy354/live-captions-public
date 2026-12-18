package local.fedora.captions;
import android.app.*;
import android.content.*;
import android.media.projection.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.provider.Settings;
import android.net.Uri;
public class Main extends Activity {
 LinearLayout box;
 Spinner src,dst;
 EditText address;
 TextView status;
 int attempt;
 void connect(){
  String host=address.getText().toString().trim();
  try{Server.validateHost(host);}
  catch(IllegalArgumentException e){address.setError("Enter a Tailscale IPv4 address");address.requestFocus();return;}
  SharedPreferences prefs=getPreferences(0);
  String saved=host.equals(prefs.getString("host",""))?prefs.getString("pem",""):"";
  int current=++attempt;
  status.setText("Connecting…");
  new Thread(()->{
   try{
    String pem=Server.connect(host,saved);
    runOnUiThread(()->{
     if(!validAttempt(current,host))return;
     prefs.edit().putString("host",host).putString("pem",pem).apply();
     status.setText("Connected");
     start();
    });
   }catch(Exception e){
    runOnUiThread(()->{
     if(validAttempt(current,host))status.setText(
      e instanceof javax.net.ssl.SSLException || e instanceof java.security.cert.CertificateException
      ? "Certificate check failed. Verify the server before resetting."
      : "Unreachable. Check the IP, Tailscale and server.");
    });
   }
  }).start();
 }
 boolean validAttempt(int current,String host){
  return current==attempt && !isFinishing() && !isDestroyed() && host.equals(address.getText().toString().trim());
 }
 void forget(){
  new AlertDialog.Builder(this).setTitle("Forget saved server?")
   .setMessage("This stops captions and removes the saved certificate. Only reconnect to a server you trust.")
   .setNegativeButton("Cancel",null).setPositiveButton("Forget",(d,w)->{
    ++attempt;
    stopService(new Intent(this,Capture.class));
    getPreferences(0).edit().remove("host").remove("pem").apply();
    address.setText("");status.setText("Enter your server IP");
   }).show();
 }
 String[] codes={"en","vi","ja","zh","off"};
 void label(String text,int size){
  TextView v=new TextView(this);v.setText(text);v.setTextSize(size);v.setPadding(0,24,0,12);box.addView(v);
 }
 Spinner choice(boolean target){
  Spinner s=new Spinner(this);
  String[] names={"English","Tiếng Việt","日本語","中文",target?"Captions only":"Auto-detect"};
  s.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,names));
  s.setSelection(getPreferences(0).getInt(target?"dst":"src",target?1:4));box.addView(s);return s;
 }
 void button(String text, View.OnClickListener listener){
  Button b=new Button(this);b.setText(text);b.setOnClickListener(listener);box.addView(b);
 }
 public void onCreate(Bundle b){
  super.onCreate(b);
  ScrollView scroll=new ScrollView(this);box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
  box.setPadding(52,110,52,110);scroll.addView(box);setContentView(scroll);
  label("Live Captions",30);
  label("Server IP  ·  Tailscale",14);
  address=new EditText(this);
  address.setId(101);
  address.setSingleLine();
  address.setHint("100.x.x.x");
  address.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
  address.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789."));
  address.setText(getPreferences(0).getString("host",""));
  box.addView(address);
  status=new TextView(this);status.setTextSize(14);
  status.setText(address.length()==0?"Enter your computer’s Tailscale IP once.":"Saved server");
  box.addView(status);
  address.addTextChangedListener(new android.text.TextWatcher(){
   public void beforeTextChanged(CharSequence s,int a,int b,int c){}
   public void onTextChanged(CharSequence s,int a,int b,int c){++attempt;status.setText("Tap Start captions to connect");}
   public void afterTextChanged(android.text.Editable e){}
  });
  label("Video language",14);src=choice(false);label("Translate into",14);dst=choice(true);
  label("Allow audio and display over apps. Choose Entire screen when Android asks. Then play your video. Drag captions to move.",15);
  button("Start captions",v->connect());
  button("Stop captions",v->{++attempt;stopService(new Intent(this,Capture.class));status.setText("Stopped");});
  button("Forget saved server",v->forget());
 }
 void start(){
  if(!address.getText().toString().trim().equals(getPreferences(0).getString("host",""))){connect();return;}
  if(checkSelfPermission("android.permission.RECORD_AUDIO")!=0){requestPermissions(new String[]{"android.permission.RECORD_AUDIO"},1);return;}
  if(!Settings.canDrawOverlays(this)){startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())),3);return;}
  getPreferences(0).edit().remove("code").putInt("src",src.getSelectedItemPosition()).putInt("dst",dst.getSelectedItemPosition()).apply();
  stopService(new Intent(this,Capture.class));
  startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(),2);
 }
 public void onRequestPermissionsResult(int req,String[] permissions,int[] results){
  super.onRequestPermissionsResult(req,permissions,results);
  if(req==1 && results.length>0 && results[0]==0)start();
 }
 public void onActivityResult(int req,int result,Intent data){
  super.onActivityResult(req,result,data);

  if(req==3 && Settings.canDrawOverlays(this))start();
  if(req==2 && result==RESULT_OK && data!=null)
   startForegroundService(new Intent(this,Capture.class).putExtra("data",data)
    .putExtra("host",getPreferences(0).getString("host",""))
    .putExtra("pem",getPreferences(0).getString("pem",""))
    .putExtra("src",src.getSelectedItemPosition()==4?"auto":codes[src.getSelectedItemPosition()]).putExtra("dst",codes[dst.getSelectedItemPosition()]));
 }
}
