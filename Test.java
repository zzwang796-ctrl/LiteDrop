// 跨端测试客户端 · 模拟手机和平板，验证队列隔离和单独解除配对
package app.litedrop;
import java.io.*;
import java.util.*;
import java.net.*;
class Test {
 static String host="127.0.0.1";
 public static void main(String[] args)throws Exception{
    Process p=new ProcessBuilder("Check.exe").redirectError(ProcessBuilder.Redirect.INHERIT).start();
    try{
    BufferedReader r=new BufferedReader(new InputStreamReader(p.getInputStream()));
    PrintWriter w=new PrintWriter(p.getOutputStream(),true);
    if(!"READY".equals(r.readLine()))throw new IOException();
    try(DatagramSocket d=new DatagramSocket()){
      d.setSoTimeout(2000);byte[] q="LITEDROP1?".getBytes();
      d.send(new DatagramPacket(q,q.length,InetAddress.getByName(host),Link.PORT));
      DatagramPacket resp=new DatagramPacket(new byte[100],100);d.receive(resp);
      if(!new String(resp.getData()).startsWith("LITEDROP1 "))throw new IOException();
    }
    String pin,key;
    try(Link l=new Link()){
      l.open(host,"");pin=l.pin;String code=l.request("Android");
      if(!code.equals(r.readLine()))throw new IOException("code mismatch");
      key=l.finishPair();
    }
    try(Link l=new Link()){l.open(host,pin);try{l.listen("wrong");throw new AssertionError();}catch(IOException ok){}}
    try(Link l=new Link()){try{l.open(host,"wrong");throw new AssertionError();}catch(javax.net.ssl.SSLException ok){}}
    byte[] bytes=new byte[8*1024*1024+31];new Random(7).nextBytes(bytes);
    long start=System.nanoTime();
    try(Link l=new Link()){
        l.open(host,pin);l.send(key,"测试 图.png",bytes.length,new ByteArrayInputStream(bytes),v->{});
    }
    w.println("echo");
    try(Link l=new Link()){
        l.open(host,pin);l.listen(key);
        if(!l.next().equals("测试 图.png"))throw new IOException("name mismatch");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        l.receive(out,Long.parseLong(l.read()),v->{});l.write("OK");
        if(!Arrays.equals(out.toByteArray(),bytes))throw new IOException("bytes mismatch");
    }
    System.out.println("PASS discovery, pair, authentication, 8 MiB roundtrip "+(System.nanoTime()-start)/1000000+" ms");
    // Simulate onStop followed immediately by desktop queueing.
    try(Link old=new Link()){old.open(host,pin);old.listen(key);}
    w.println("echo");
    Thread.sleep(300);
    try(Link l=new Link()){
        l.open(host,pin);l.listen(key);
        if(!l.next().equals("测试 图.png"))throw new IOException("lost offline queue");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        l.receive(out,Long.parseLong(l.read()),v->{});l.write("OK");
        if(!Arrays.equals(out.toByteArray(),bytes))throw new IOException("queue corrupt");
    }
    try(Link l=new Link()){
        l.open(host,pin);l.send(key,"测试 图.png",0,new ByteArrayInputStream(new byte[0]),v->{});
    }
    try(Link l=new Link()){
        l.open(host,pin);
        try{l.send(key,"partial.jpg",500,new ByteArrayInputStream(new byte[12]),v->{});throw new AssertionError();}
        catch(EOFException expected){}
    }
    Thread.sleep(400);
    w.println("validate");
    if(!"VALID".equals(r.readLine()))throw new AssertionError("duplicate, partial or persistence");
    w.println("shot");
    try(Link l=new Link()){
        l.open(host,pin);l.listen(key);
        if(!l.next().equals("shot.png"))throw new IOException();
        l.read(); // Disconnect before consuming the screenshot.
    }
    Thread.sleep(500);w.println("pending");
    String state=r.readLine();
    if(!"1:True".equals(state))throw new AssertionError("interrupted screenshot "+state);
    w.println("retry");if(!"OK".equals(r.readLine()))throw new AssertionError();
    String offer;
    try(Link l=new Link()){
      l.open(host,pin);if(!l.listen4(key)||!"shot.png".equals(l.next()))throw new AssertionError("retry");
      offer=l.offer;long size=Long.parseLong(l.read());l.write("OK");
      ByteArrayOutputStream target=new ByteArrayOutputStream();
      l.receive(target,size,v->{});if(!Arrays.equals(target.toByteArray(),bytes))throw new AssertionError("retry bytes");
      // Lose the final acknowledgement.
    }
    Thread.sleep(300);
    try(Link l=new Link()){
      l.open(host,pin);if(!l.listen4(key)||!"shot.png".equals(l.next())||!offer.equals(l.offer))throw new AssertionError("offer changed");
      l.read();l.write("DONE");
      Thread.sleep(250);w.println("pending");if(!"0:False".equals(r.readLine()))throw new AssertionError("not released");
    }
    String firstId=Link.transferId();
    byte[] small=Arrays.copyOf(bytes,65536);
    long t=System.nanoTime();
    try(Link l=new Link()){
      l.open(host,pin);l.beginBatch(key);
      for(int j=0;j<100;j++)
        l.sendItem(j==0?firstId:Link.transferId(),"batch"+j+".png",small.length,new ByteArrayInputStream(small),v->{});
    }
    System.out.println("PASS screenshot retained, ACK loss, 100 files / 1 TLS session in "+(System.nanoTime()-t)/1000000+" ms");
    try(Link l=new Link()){
      l.open(host,pin);l.beginBatch(key);
      l.sendItem(firstId,"batch0.png",small.length,new ByteArrayInputStream(small),v->{});
      l.sendItem(Link.transferId(),"speed.bin",bytes.length,new ByteArrayInputStream(bytes){
          @Override public synchronized int read(byte[] b,int off,int len){
              try{Thread.sleep(7);}catch(InterruptedException e){throw new AssertionError(e);}
              return super.read(b,off,len);
          }
      },new Link.Meter(){public void update(int value){}public void progress(int pct,double speed,long remain){
        if(speed<=0||pct<0||pct>99||remain<0)throw new AssertionError("rate");
      }});
    }
    w.println("count");if(!"100:True".equals(r.readLine()))throw new AssertionError("dedup / rate");
    System.out.println("PASS replay did not add a duplicate, speed reported");
    String padKey;
    try(Link pad=new Link()){
        pad.open(host,pin);
        String code=pad.request("Pad");
        if(!code.equals(r.readLine()))throw new AssertionError("Pad code");
        padKey=pad.finishPair();
    }
    w.println("selectFirst");if(!"OK".equals(r.readLine()))throw new AssertionError();
    w.println("echo");
    w.println("selectPad");if(!"OK".equals(r.readLine()))throw new AssertionError();
    w.println("shot");
    w.println("devices");if(!"2:Pad".equals(r.readLine()))throw new AssertionError("persist");
    try(Link tablet=new Link();Link phone=new Link()){
        tablet.open(host,pin);tablet.listen4(padKey);
        phone.open(host,pin);phone.listen4(key);
        if(!tablet.next().equals("shot.png"))throw new AssertionError("phone queue leaked");
        tablet.read();tablet.write("DONE");
        if(!phone.next().equals("测试 图.png"))throw new AssertionError("tablet queue leaked");
        phone.read();phone.write("DONE");
    }
    w.println("forget");if(!"DONE".equals(r.readLine()))throw new AssertionError();
    w.println("devices");if(!"1:Android".equals(r.readLine()))throw new AssertionError("forget one");
    try(Link phone=new Link()){phone.open(host,pin);phone.listen4(key);}
    try(Link tablet=new Link()){
        tablet.open(host,pin);
        try{tablet.listen(padKey);throw new AssertionError("forgotten tablet");}catch(IOException expected){}
    }
    System.out.println("PASS two devices active, independent queues, persistence and selective revocation");
    w.println("forget");
    if(!"DONE".equals(r.readLine()))throw new AssertionError();
    try(Link l=new Link()){
        l.open(host,pin);
        try{l.listen(key);throw new AssertionError("accepted forgotten peer");}catch(IOException expected){}
    }
    System.out.println("PASS offline queue, reconnect, duplicate, partial cleanup, saved pairing and revocation");
    w.println("stop");
    }finally{p.destroy();}
 }
}
