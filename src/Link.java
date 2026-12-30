// 安卓连接协议 · 识别附近的安卓设备，支持双向配对握手
package app.litedrop;
import java.io.*;
import java.net.*;
import java.util.*;
import java.security.*;
import java.security.cert.*;
import javax.net.ssl.*;
import static java.nio.charset.StandardCharsets.*;

final class Link implements Closeable {
    static final int PORT=43827;
    static final long MAX=16L<<30;
    interface Meter { void update(int percent); default void progress(int percent,double rate,long remaining){update(percent);} }
    final Socket raw;
    Link(){raw=new Socket();}
    Link(SSLSocket socket)throws IOException{
        raw=tls=socket;
        socket.setSoTimeout(15000);
        socket.setTcpNoDelay(true);
        socket.startHandshake();
        in=new BufferedInputStream(socket.getInputStream(),32768);
        out=socket.getOutputStream();
    }
    private SSLSocket tls;
    private InputStream in;
    private OutputStream out;
    String pin,offer;
    boolean modern;
    static String transferId(){return UUID.randomUUID().toString().replace("-","");}
    static String hex(byte[] b){
        StringBuilder s=new StringBuilder();
        for(byte v:b)s.append(Integer.toHexString(256+(v&255)).substring(1));
        return s.toString();
    }
    static byte[] hash(byte[] b)throws Exception{return MessageDigest.getInstance("SHA-256").digest(b);}
    // On first contact the user verifies a code bound to this certificate.
    void open(String host,final String expected)throws Exception{
        if(!host.matches("[0-9.]{7,15}"))throw new IOException("请填写设备 IPv4 地址");
        raw.connect(new InetSocketAddress(host,PORT),2600);
        raw.setTcpNoDelay(true);raw.setSoTimeout(15000);
        SSLContext ctx=SSLContext.getInstance("TLS");
        ctx.init(null,new TrustManager[]{new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] c,String a)throws CertificateException{throw new CertificateException();}
            public void checkServerTrusted(X509Certificate[] c,String a)throws CertificateException{
                try{pin=hex(hash(c[0].getEncoded()));}
                catch(Exception e){throw new CertificateException(e);}
                if(!expected.isEmpty()&&!expected.equals(pin))throw new CertificateException("设备身份已变化");
            }
        }},null);
        tls=(SSLSocket)ctx.getSocketFactory().createSocket(raw,host,PORT,true);
        tls.setEnabledProtocols(new String[]{"TLSv1.2"});tls.startHandshake();
        if(pin==null||(!expected.isEmpty()&&!expected.equals(pin)))throw new SSLException("设备身份已变化");
        in=new BufferedInputStream(tls.getInputStream(),32768);out=tls.getOutputStream();
    }
    void write(String line)throws IOException{out.write((line+"\n").getBytes(UTF_8));out.flush();}
    String read()throws IOException{
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        while(b.size()<1024){int i=in.read();if(i<0)throw new EOFException();if(i==10)return b.toString("UTF-8");b.write(i);}
        throw new IOException("消息格式错误");
    }
    String callerPin,challenge;
    boolean mobile;
    String request(String model)throws Exception{return request(model,null);}
    static String code(String pin,String id)throws Exception{
        byte[] h=hash((pin+id).getBytes(US_ASCII));
        long n=0;
        for(int i=0;i<4;i++)n=(n<<8)+(h[i]&255);
        return String.format(Locale.US,"%06d",n%1000000);
    }
    String request(String model,String localPin)throws Exception{
        byte[] nonce=new byte[32];new SecureRandom().nextBytes(nonce);
        challenge=hex(nonce);
        callerPin=localPin;
        String id=localPin==null?challenge:hex(hash((localPin+challenge).getBytes(US_ASCII)));
        tls.setSoTimeout(75000);
        write("PAIR\n"+id+"\n"+model.replaceAll("[\\r\\n]"," "));
        return code(pin,id);
    }
    String finishPair()throws IOException{
        String key=read();
        if(key.equals("MOBILE")){
            if(callerPin==null)throw new IOException("本机直连接收服务尚未就绪");
            mobile=true;
            write(callerPin+"\n"+challenge);
            key=read();
        }
        if(key.equals("BUSY"))throw new IOException("对方正在配对或已经配对");
        if(!key.matches("[0-9a-f]{64}"))throw new IOException("配对未通过");
        write("OK");ack();return key;
    }
    void ack()throws IOException{
        String r=read();if(!r.equals("OK"))throw new IOException(r.equals("DENIED")?"配对已失效，请解除后重连":"对方未确认接收");
    }
    void listen(String key)throws IOException{write("GET\n"+key);ack();}
    boolean listen4(String key)throws IOException{
        write("GET4\n"+key);
        try{ack();modern=true;return true;}
        catch(EOFException|SocketException closed){return false;}
    }
    void beginBatch(String key)throws IOException{write("BATCH\n"+key);ack();}
    void sendItem(String id,String name,long size,InputStream source,Meter meter)throws IOException{
        if(size<0||size>MAX)throw new IOException("文件大小超出限制");
        write(id+"\n"+name.replaceAll("[\\r\\n]","_")+"\n"+size);
        String reply=read();
        if(reply.equals("DONE"))return;
        if(!reply.equals("OK"))throw new IOException("设备未能接收文件");
        pump(source,out,size,meter);ack();
    }
    String next()throws IOException{
        while(true){
            String r=read();if(r.equals("PING")){write("OK");continue;}
            if(modern&&r.equals("FILE4")){
                offer=read();
                if(!offer.matches("[0-9a-f]{32}"))throw new IOException("传输编号无效");
            }else if(!modern&&r.equals("FILE"))offer=null;
            else throw new IOException("接收失败");
            String name=read();if(name.isEmpty()||name.contains("/")||name.contains("\\")||name.equals(".")||name.equals(".."))throw new IOException("文件名无效");
            return name;
        }
    }
    void receive(OutputStream target,long size,Meter meter)throws IOException{pump(in,target,size,meter);}
    void send(String key,String name,long size,InputStream source,Meter meter)throws IOException{
        write("PUT\n"+key+"\n"+name.replaceAll("[\\r\\n]","_")+"\n"+size);ack();pump(source,out,size,meter);ack();
    }
    static void pump(InputStream src,OutputStream dest,long size,Meter meter)throws IOException{
        if(size<0||size>MAX)throw new IOException("超出 16 GB 限制");
        byte[] buf=new byte[131072];long done=0,prev=0,t=System.nanoTime();
        while(done<size){
            int n=src.read(buf,0,(int)Math.min(buf.length,size-done));
            if(n<0)throw new EOFException();
            dest.write(buf,0,n);done+=n;
            long now=System.nanoTime();
            if(now-t>250000000){meter.progress(Math.min(99,(int)(100*done/size)),(done-prev)*1e9/(now-t),size-done);prev=done;t=now;}
        }
        dest.flush();
    }
    public void close(){try{raw.close();}catch(IOException ignored){}}
    static Map<String,String> discover()throws IOException{
        Map<String,String> list=new LinkedHashMap<>();
        try(DatagramSocket d=new DatagramSocket()){
            d.setBroadcast(true);d.setSoTimeout(250);
            byte[] q="LITEDROP1?".getBytes(US_ASCII);
            Set<InetAddress> targets=new HashSet<>();
            targets.add(InetAddress.getByName("255.255.255.255"));
            for(NetworkInterface ni:Collections.list(NetworkInterface.getNetworkInterfaces())){
                for(InterfaceAddress ia:ni.getInterfaceAddresses())if(ia.getBroadcast()!=null)targets.add(ia.getBroadcast());
            }
            for(InetAddress addr:targets)try{d.send(new DatagramPacket(q,q.length,addr,PORT));}catch(IOException ignored){}
            byte[] mobile="LITEDROP5?".getBytes(US_ASCII);
            for(InetAddress addr:targets)try{d.send(new DatagramPacket(mobile,mobile.length,addr,PORT));}catch(IOException ignored){}
            long end=System.nanoTime()+800000000;
            while(System.nanoTime()<end){
                DatagramPacket p=new DatagramPacket(new byte[200],200);
                try{d.receive(p);}catch(SocketTimeoutException e){continue;}
                String v=new String(p.getData(),0,p.getLength(),UTF_8);
                if((v.startsWith("LITEDROP1 ")||v.startsWith("LITEDROP5 "))&&p.getPort()==PORT
                        &&NetworkInterface.getByInetAddress(p.getAddress())==null)
                    list.put(p.getAddress().getHostAddress(),v.substring(10).trim());
            }
        }
        return list;
    }
}
