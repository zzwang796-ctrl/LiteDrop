// 安卓直传协议测试 · 验证配对、心跳、双向收发、去重和解除配对
package app.litedrop;

import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.*;

class DirectTest implements Mobile.Host {
    volatile String name,ip,pin,key,code;
    volatile int received;
    volatile byte[] data;
    final Mobile server;
    DirectTest(String host,String label)throws Exception{
        char[] password=System.getenv("LITEDROP_TEST_PASS").toCharArray();
        KeyStore store=KeyStore.getInstance("PKCS12");
        try(FileInputStream stream=new FileInputStream(label+".p12")){store.load(stream,password);}
        server=new Mobile(InetAddress.getByName(host),store,password,label,label,this);
        server.start();
    }
    public boolean approve(String name,String code){this.code=code;return true;}
    public void remember(String name,String ip,String pin,String token){
        this.name=name;this.ip=ip;this.pin=pin;this.key=token;
    }
    public String peer(String token){return token.equals(key)?name:null;}
    public void receive(Link link,String sender,String name,long length)throws Exception{
        ByteArrayOutputStream target=new ByteArrayOutputStream();
        link.receive(target,length,pct->{});
        data=target.toByteArray();received++;
    }
    public void failed(Exception e){throw new AssertionError(e);}
    void send(String id,byte[] bytes)throws Exception{
        try(Link l=new Link()){
            l.open(ip,pin);
            l.beginBatch(key);
            l.sendItem(id,"日落.jpg",bytes.length,new ByteArrayInputStream(bytes),v->{});
            l.write("END");
        }
    }
    public static void main(String[] args)throws Exception{
        DirectTest phone=new DirectTest("127.0.0.4","phone"),pad=new DirectTest("127.0.0.5","tablet");
        try{
            phone.ip="127.0.0.5";
            phone.name="tablet";
            try(Link l=new Link()){
                l.raw.bind(new InetSocketAddress("127.0.0.4",0));
                l.open(phone.ip,"");
                phone.pin=l.pin;
                String code=l.request("phone",phone.server.pin);
                phone.key=l.finishPair();
                if(!l.mobile||!code.equals(pad.code)||!phone.key.equals(pad.key))throw new AssertionError();
            }
            try(Link l=new Link()){
                l.open(phone.ip,phone.pin);l.listen4(phone.key);
                if(!l.read().equals("PING"))throw new AssertionError();
                l.write("OK");
                byte[] image=new byte[2097153];
                new Random(8).nextBytes(image);
                String id=Link.transferId();
                phone.send(id,image);phone.send(id,image);
                if(pad.received!=1||!Arrays.equals(image,pad.data))throw new AssertionError("mobile batch");
                byte[] note="照片与文字 https://example.org".getBytes(UTF_8);
                pad.send(Link.transferId(),note);
                if(phone.received!=1||!Arrays.equals(note,phone.data))throw new AssertionError("reverse");
                pad.key=null;
                try{phone.send(Link.transferId(),image);throw new AssertionError("revocation");}catch(IOException expected){}
                System.out.println("PASS Android protocol pairing, heartbeat, 2 MiB transfer, dedup, reverse transfer, revoke");
            }
        }finally{phone.server.close();pad.server.close();}
    }
}
