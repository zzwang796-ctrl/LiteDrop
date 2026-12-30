// 安卓前台接收服务 · 响应设备发现和配对请求，接收文件并去重
package app.litedrop;

import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.*;
import static java.nio.charset.StandardCharsets.*;

final class Mobile implements Closeable {
    interface Host {
        boolean approve(String name,String code)throws Exception;
        void remember(String name,String ip,String pin,String token)throws Exception;
        String peer(String token);
        void receive(Link link,String sender,String name,long length)throws Exception;
        void failed(Exception e);
    }
    private final Host ui;
    private final String model;
    final String pin;
    private final SSLServerSocket server;
    private final DatagramSocket discovery;
    private final Set<Socket> clients=new HashSet<>();
    private final AtomicBoolean pairing=new AtomicBoolean();
    private final Object saving=new Object();
    private final LinkedHashSet<String> completed=new LinkedHashSet<>();
    private volatile boolean closed;
    Mobile(InetAddress bind,KeyStore store,char[] password,String alias,String model,Host ui)throws Exception{
        this.ui=ui;
        this.model=model.replaceAll("[\\r\\n]"," ");
        pin=Link.hex(Link.hash(store.getCertificate(alias).getEncoded()));
        KeyManagerFactory factory=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(store,password);
        SSLContext ctx=SSLContext.getInstance("TLS");
        ctx.init(factory.getKeyManagers(),null,null);
        server=(SSLServerSocket)ctx.getServerSocketFactory().createServerSocket();
        try{
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(bind,Link.PORT));
            server.setEnabledProtocols(new String[]{"TLSv1.2"});
            discovery=new DatagramSocket(new InetSocketAddress(bind,Link.PORT));
        }catch(Exception e){server.close();throw e;}
    }
    void start(){
        new Thread(this::announce,"Nearby").start();
        new Thread(this::accept,"Direct").start();
    }
    private void announce(){
        byte[] answer=("LITEDROP5 "+model).getBytes(UTF_8);
        while(!closed){
            try{
                DatagramPacket p=new DatagramPacket(new byte[64],64);
                discovery.receive(p);
                if("LITEDROP5?".equals(new String(p.getData(),0,p.getLength(),US_ASCII)))
                    discovery.send(new DatagramPacket(answer,answer.length,p.getSocketAddress()));
            }catch(IOException e){if(!closed)ui.failed(e);break;}
        }
    }
    private void accept(){
        while(!closed){
            try{
                SSLSocket socket=(SSLSocket)server.accept();
                synchronized(clients){
                    if(closed||clients.size()>=12){socket.close();continue;}
                    clients.add(socket);
                }
                new Thread(()->handle(socket),"Incoming").start();
            }catch(IOException e){if(!closed)ui.failed(e);break;}
        }
    }
    private void pair(Link link,String id)throws Exception{
        String name=link.read().trim();
        if(name.length()>60||name.isEmpty()||!id.matches("[a-f0-9]{64}")||!pairing.compareAndSet(false,true)){
            link.write("BUSY");return;
        }
        try{
            link.write("MOBILE");
            String other=link.read(),nonce=link.read();
            if(other.equals(pin)||!other.matches("[a-f0-9]{64}")||!nonce.matches("[a-f0-9]{64}")
                ||!id.equals(Link.hex(Link.hash((other+nonce).getBytes(US_ASCII)))))return;
            if(!ui.approve(name,Link.code(pin,id))||closed){link.write("NO");return;}
            byte[] secret=new byte[32];
            new SecureRandom().nextBytes(secret);
            String token=Link.hex(secret);
            link.write(token);
            link.ack();
            if(closed)return;
            ui.remember(name,link.raw.getInetAddress().getHostAddress(),other,token);
            link.write("OK");
        }finally{pairing.set(false);}
    }
    private void handle(SSLSocket socket){
        boolean transferring=false;
        try(SSLSocket connection=socket;Link link=new Link(connection)){
            String op=link.read(),token=link.read();
            if(op.equals("PAIR")){pair(link,token);return;}
            String sender=ui.peer(token);
            if(sender==null){link.write("DENIED");return;}
            if(op.equals("GET4")){
                link.write("OK");
                while(!closed&&ui.peer(token)!=null){
                    link.write("PING");link.ack();Thread.sleep(2500);
                }
                return;
            }
            if(!op.equals("BATCH"))return;
            link.write("OK");
            while(!closed){
                String id=link.read();
                if(id.equals("END"))return;
                String name=link.read();
                long length=Long.parseLong(link.read());
                if(!id.matches("[a-f0-9]{32}")||name.isEmpty()||name.length()>240||name.contains("/")
                    ||name.contains("\\")||name.equals(".")||name.equals("..")||name.indexOf(0)>=0
                    ||length<0||length>Link.MAX)return;
                synchronized(saving){
                    if(closed||ui.peer(token)==null)return;
                    if(completed.contains(token+id)){link.write("DONE");continue;}
                    link.write("OK");
                    transferring=true;
                    ui.receive(link,sender,name,length);
                    transferring=false;
                    completed.add(token+id);
                    if(completed.size()>128)completed.remove(completed.iterator().next());
                    link.write("OK");
                }
            }
        }catch(Exception e){
            if(transferring&&!closed)ui.failed(e);
        }finally{synchronized(clients){clients.remove(socket);}}
    }
    public void close(){
        closed=true;
        discovery.close();
        try{server.close();}catch(IOException ignored){}
        synchronized(clients){
            for(Socket s:clients)try{s.close();}catch(IOException ignored){}
        }
    }
}
