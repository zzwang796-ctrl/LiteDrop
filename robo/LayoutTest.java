// 安卓界面测试 · 检查旧配对迁移、设备选择和文字分享
package app.litedrop;
import android.view.*;
import android.content.*;
import android.graphics.*;
import android.widget.*;
import android.os.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import java.io.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="zh-rCN-w390dp-h844dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LayoutTest {
    static void paint(Main a,int w,int h,String path)throws Exception{
        View v=a.page;
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        v.layout(0,0,w,h);
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        try(FileOutputStream f=new FileOutputStream(path)){b.compress(Bitmap.CompressFormat.PNG,100,f);}
    }
    @Test public void releaseVersions(){
        Assert.assertTrue(Main.newer("0.10.0","0.9.9"));
        Assert.assertFalse(Main.newer("0.5.0","0.5.0"));
        Assert.assertFalse(Main.newer("0.4.9","0.5.0"));
    }
    @Test(expected=IllegalArgumentException.class)
    public void rejectPreview(){
        Main.newer("0.6.0-beta","0.5.0");
    }
    @Test public void legacyPairing(){
        android.app.Application context=RuntimeEnvironment.getApplication();
        context.getSharedPreferences("peer",0).edit().clear().putString("key","oldKey")
                .putString("pin","oldPin").putString("host","192.168.1.50").putString("name","PC").commit();
        Main instance=Robolectric.buildActivity(Main.class).create().get();
        Assert.assertEquals("oldKey",instance.profile("oldPin").optString("key"));
        instance.remember("newPin","newKey","192.168.1.51","Pad",true);
        instance.queueText("hi");
        instance.autoSend=true;
        instance.selectDevice("newPin");
        Assert.assertEquals("Pad",instance.get("name"));
        Assert.assertFalse(instance.autoSend);
        Assert.assertEquals(1,instance.pending.size());
        Assert.assertTrue(instance.profile("newPin").optBoolean("direct"));
        Assert.assertEquals("oldKey",instance.profile("oldPin").optString("key"));
        instance.prefs.edit().clear().commit();
        instance.devices.edit().clear().commit();
    }
    @Test public void layouts()throws Exception{
        Main a=Robolectric.buildActivity(Main.class).create().get();
        a.connected=true;
        a.prefs.edit().putString("key","test").putString("host","192.168.1.26").putString("name","DESKTOP").commit();
        a.status("DESKTOP","已连接  ·  可接收文件\n192.168.1.26");
        paint(a,390,844,"empty.png");
        for(int i=0;i<32;i++)a.record(i%2==0,"IMG_20261227_1000"+i+".jpg",1536074,null,"相册「轻传」");
                String[] data={"海岸日落.jpg","Screenshot_20261227_1105.png","旅行计划.pdf","山间薄雾.jpg","桌面壁纸_04.webp","轻传使用说明.txt","IMG_261207_100034.HEIC","IMG_251027_103535.jpg"};
        for(int i=0;i<data.length;i++){
            org.json.JSONObject entry=a.entries.get(i);
            if(i==2)entry.put("location","下载「轻传」");entry.put("name",data[i]).put("size",(i+1)*371102).put("time",System.currentTimeMillis()-1200000L*i);
            if(i==2||i==5)continue;
            Bitmap img=Bitmap.createBitmap(112,112,Bitmap.Config.ARGB_8888);
            Canvas cv=new Canvas(img);Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
            int[] palette={0xffec8666,0xff57c1cf,0xfff5c092,0xff799bd0,0xffb292df,0xff5778b9,0xff6dbeb4,0xfff1ad8f};
            ink.setShader(new LinearGradient(0,0,0,96,palette[i],0xfffff1cc,Shader.TileMode.CLAMP));cv.drawPaint(ink);
            ink.setShader(null);ink.setColor(0xfffff0c3);cv.drawCircle(82-i*8,40+i,15,ink);
            ink.setColor(0xaa345c83);cv.drawOval(-52,51+i*2,94,138,ink);
            ink.setColor(0xff265469);cv.drawOval(18,78-i*3,171,146,ink);
            ByteArrayOutputStream out=new ByteArrayOutputStream();img.compress(Bitmap.CompressFormat.JPEG,78,out);
            if(i<2){File source=new File(a.getFilesDir(),"scene"+i+".png");
            try(FileOutputStream f=new FileOutputStream(source)){Bitmap.createScaledBitmap(img,800,500,true).compress(Bitmap.CompressFormat.PNG,100,f);}
            entry.put("uri",android.net.Uri.fromFile(source).toString());}
            entry.put("thumb",android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP));
        }
        a.renderHistory();a.persist();
        Assert.assertEquals(30,a.entries.size());
        paint(a,390,844,"phone.png");a.rows.getChildAt(0).performClick();
        a.previews.submit(()->{}).get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        paint(a,390,844,"viewer.png");
        Assert.assertTrue("full image",a.original);
        Assert.assertEquals(0,a.photoIndex);
        a.zoom.performClick();Assert.assertTrue(a.photo.scale>1);a.zoom.performClick();
        long time=SystemClock.uptimeMillis();
        a.photo.onTouchEvent(MotionEvent.obtain(time,time,MotionEvent.ACTION_DOWN,280,135,0));
        a.photo.onTouchEvent(MotionEvent.obtain(time,time+250,MotionEvent.ACTION_UP,30,140,0));
        Assert.assertEquals(1,a.photoIndex);
        a.display(2);a.previews.submit(()->{}).get();Shadows.shadowOf(Looper.getMainLooper()).idle();
        Assert.assertFalse(a.original);Assert.assertTrue(a.metadata.getText().toString().contains("缩略图"));
        a.onBackPressed();Assert.assertNull(a.viewer);
        paint(a,390,844,"phone.png");
        a.remember("desk","test","192.168.1.26","DESKTOP",false);
        a.remember("tablet","alternate","192.168.1.27","Xiaomi Pad 8",true);
        a.prefs.edit().putString("pin","desk").commit();
        a.chooseDevice();
        Assert.assertEquals(2,a.devices.getAll().size());
        paint(a,390,844,"devices.png");
        a.onBackPressed();
        Assert.assertTrue(a.profile("tablet").optBoolean("direct"));
        a.controls.performLongClick();
        Assert.assertEquals(2,a.sheet.getChildCount());
        paint(a,390,844,"select.png");a.onBackPressed();Assert.assertNull(a.shade);
        a.manual.performClick();paint(a,390,844,"settings.png");Assert.assertTrue(a.paper.getLeft()>75);Assert.assertTrue(a.paper.getTop()>=55);
        a.sheet.getChildAt(4).performClick();paint(a,390,844,"ip.png");
        a.ipField.setText("192.168.300.2");a.submitIp();Assert.assertEquals(View.VISIBLE,a.error.getVisibility());
        Assert.assertEquals("192.168.1.26",a.get("host"));a.onBackPressed();
        a.manual.performClick();a.sheet.getChildAt(6).performClick();
        paint(a,390,844,"forget.png");a.onBackPressed();Assert.assertTrue(a.paired());
        a.inspect(a.entries.get(2));paint(a,390,844,"detail.png");a.shade.performClick();Assert.assertNull(a.sheet);
        for(int i:new int[]{1,2,0}){
            a.clearHistory.performClick();
            if(i==1)paint(a,390,844,"filters.png");
            a.sheet.getChildAt(i).performClick();
            Assert.assertEquals(i,a.filter);Assert.assertEquals(i==0?59:29,a.rows.getChildCount());
        }
        RuntimeEnvironment.setQualifiers("zh-rCN-w1100dp-h720dp-land-mdpi");
        a.arrange();
        paint(a,1100,720,"tablet.png");a.manual.performClick();paint(a,1100,720,"tablet-menu.png");Assert.assertTrue(a.paper.getLeft()>200&&a.paper.getRight()<510);a.onBackPressed();
        Main b=Robolectric.buildActivity(Main.class).create().get();
        Assert.assertEquals(30,b.entries.size());Assert.assertEquals(6,b.thumbs.size());
        b.clearHistory.performClick();b.sheet.getChildAt(4).performClick();
        paint(b,1100,720,"clear.png");
        LinearLayout foot=(LinearLayout)b.sheet.getChildAt(b.sheet.getChildCount()-1);
        foot.getChildAt(0).performClick();Assert.assertEquals(30,b.entries.size());
        b.clearHistory.performClick();b.sheet.getChildAt(4).performClick();
        foot=(LinearLayout)b.sheet.getChildAt(b.sheet.getChildCount()-1);
        foot.getChildAt(1).performClick();
        Assert.assertEquals(0,b.entries.size());
        b.addUri(android.net.Uri.parse("content://media/1"));
        b.addUri(android.net.Uri.parse("content://media/1"));
        Assert.assertEquals(2,b.pendingIds.size());Assert.assertNotEquals(b.pendingIds.get(0),b.pendingIds.get(1));
        b.resetPending();Assert.assertTrue(b.pendingIds.isEmpty()&&b.pending.isEmpty());
        b.handle(new android.content.Intent(android.content.Intent.ACTION_SEND).putExtra(android.content.Intent.EXTRA_TEXT,"轻传链接"));
        Assert.assertEquals("轻传链接",new String(b.textBytes,java.nio.charset.StandardCharsets.UTF_8));
        Assert.assertFalse(b.autoSend);
        b.resetPending();
        b.visible=true;b.connected=true;b.status("DESKTOP","ok");
        b.meter(b.generation.get(),"接收中  测试文件").progress(48,12400000,52000000);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Assert.assertTrue(b.progress.getText().toString().contains("12.4 MB/s"));
        Assert.assertEquals(48,b.bar.getProgress());
        paint(b,1100,720,"speed.png");
    }
}


