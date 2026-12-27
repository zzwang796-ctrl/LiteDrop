using System;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Net.Security;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using System.Threading;

class DropServer {
    public const int Port=43827;
    const long Limit=16L*1024*1024*1024;
    readonly string root,folder;
    readonly object gate=new object();
    readonly HashSet<string> tempImages=new HashSet<string>();
    void ReleaseImage(string path){
        lock(gate){
            if(tempImages.Remove(path))try{File.Delete(path);}catch(IOException){}catch(UnauthorizedAccessException){}
        }
    }
    class Job {
        public string Path,Id=Guid.NewGuid().ToString("N");
        public int Retries,Epoch;
    }
    readonly LinkedList<Job> files=new LinkedList<Job>();
    readonly Queue<string> completed=new Queue<string>();
    int epoch;
    Job running;
    public volatile bool Paused;
    public Action<string> Received;
    public void Retry(){
        lock(gate){if(files.Count>0)files.First.Value.Retries=0;Paused=false;}
        wake.Set();Refresh();
    }
    void EmptyQueue(){
        epoch++;Paused=false;
        foreach(var job in files)ReleaseImage(job.Path);
        files.Clear();
    }
    readonly AutoResetEvent wake=new AutoResetEvent(false);
    readonly Semaphore slots=new Semaphore(12,12);
    readonly X509Certificate2 cert;
    readonly string pin;
    volatile string token="";
    public volatile string Device="";
    volatile TcpClient receiver;
    int pairing;
    public bool Online {get{return receiver!=null;}}
    public int Pending {get{lock(gate)return files.Count;}}
    public Func<string,string,bool> Approve;
    public Action<string,int> Report;
    public Action Refresh;
    static string Hex(byte[] b){return BitConverter.ToString(b).Replace("-","").ToLowerInvariant();}
    static byte[] Hash(byte[] data){using(var h=SHA256.Create())return h.ComputeHash(data);}
    static byte[] Protect(byte[] b){return ProtectedData.Protect(b,null,DataProtectionScope.CurrentUser);}
    static byte[] Load(string p){return ProtectedData.Unprotect(File.ReadAllBytes(p),null,DataProtectionScope.CurrentUser);}
    public DropServer(string config,string dest){
        root=config;folder=dest; Directory.CreateDirectory(root);Directory.CreateDirectory(folder);
        string path=Path.Combine(root,"identity");
        if(!File.Exists(path)){
            using(var k=new RSACng(2048)){
                var req=new CertificateRequest("CN=LiteDrop",k,HashAlgorithmName.SHA256,RSASignaturePadding.Pkcs1);
                using(var c=req.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1),DateTimeOffset.UtcNow.AddYears(10)))
                    File.WriteAllBytes(path,Protect(c.Export(X509ContentType.Pfx)));
            }
        }
        cert=new X509Certificate2(Load(path));pin=Hex(Hash(cert.RawData));
        path=Path.Combine(root,"peer");
        if(File.Exists(path)){
            var s=Encoding.UTF8.GetString(Load(path));token=s.Substring(0,64);Device=s.Substring(64);
        }
    }
    public void Forget(){
        lock(gate){
            File.Delete(Path.Combine(root,"peer")); token="";Device="";EmptyQueue();completed.Clear();
            if(receiver!=null)receiver.Close();receiver=null;
        }
        wake.Set();Refresh();
    }
    public void Add(string path,bool screenshot=false){
        lock(gate){
            if(token=="")throw new Exception("请先在平板上连接这台电脑");
            if(new FileInfo(path).Length>Limit)throw new Exception("单个文件上限为 16 GB");
            if(screenshot)tempImages.Add(path);files.AddLast(new Job{Path=path,Epoch=epoch});
        }
        wake.Set();Refresh();
    }
    public void Clear(){lock(gate)EmptyQueue();wake.Set();Refresh();}
    static void Run(ThreadStart f){new Thread(f){IsBackground=true}.Start();}
    public void Start(bool local){
        var addr=local?IPAddress.Loopback:IPAddress.Any;
        var listener=new TcpListener(addr,Port);
        listener.Start(12);
        var udp=new UdpClient(new IPEndPoint(addr,Port));
        Run(delegate{
            while(true)try{
                IPEndPoint from=null;
                var query=udp.Receive(ref from);
                if(Encoding.ASCII.GetString(query)!="LITEDROP1?")continue;
                var answer=Encoding.UTF8.GetBytes("LITEDROP1 "+Environment.MachineName);
                udp.Send(answer,answer.Length,from);
            }catch(SocketException){Thread.Sleep(100);}
        });
        Run(delegate{
            while(true){
                var c=listener.AcceptTcpClient();
                if(!slots.WaitOne(0)){c.Close();continue;}
                Run(delegate{try{Handle(c);}finally{slots.Release();}});
            }
        });
    }
    static string Read(Stream s){
        var b=new byte[1024]; int n=0;
        while(n<b.Length){int v=s.ReadByte();if(v<0)throw new EndOfStreamException();if(v==10)return Encoding.UTF8.GetString(b,0,n);b[n++]=(byte)v;}
        throw new InvalidDataException();
    }
    static void Write(Stream s,string line){
        var b=Encoding.UTF8.GetBytes(line+"\n");s.Write(b,0,b.Length);
    }
    static string Clean(string name){
        foreach(char ch in Path.GetInvalidFileNameChars())name=name.Replace(ch,'_');
        name=name.Trim(' ','.');
        if(name.Length==0 || name.Length>180)throw new InvalidDataException();
        if(System.Text.RegularExpressions.Regex.IsMatch(name,@"^(CON|PRN|AUX|NUL|COM\d|LPT\d) *(\.|$)",System.Text.RegularExpressions.RegexOptions.IgnoreCase))name="_"+name;
        return name;
    }
    void Handle(TcpClient c){
        bool active=false,modern=false;Job current=null;
        try{
            using(c)using(var s=new SslStream(c.GetStream(),false)){
                c.NoDelay=true;c.ReceiveTimeout=10000;c.SendTimeout=15000;
                s.AuthenticateAsServer(cert,false,SslProtocols.Tls12,false);
                string op=Read(s),key=Read(s);
                if(op=="PAIR"){
                    if(token!=""||key.Length!=64||Interlocked.CompareExchange(ref pairing,1,0)!=0){Write(s,"BUSY");return;}
                    try{
                        var name=Clean(Read(s)); if(name.Length>60) return;
                        var h=Hash(Encoding.ASCII.GetBytes(pin+key));
                        string code=(((uint)h[0]<<24 | (uint)h[1]<<16 | (uint)h[2]<<8 | h[3])%1000000).ToString("D6");
                        if(!Approve(name,code)){Write(s,"NO");return;}
                        var b=new byte[32];using(var rng=RandomNumberGenerator.Create())rng.GetBytes(b);
                        string secret=Hex(b);
                        Write(s,secret);if(Read(s)!="OK")return;
                        lock(gate){
                            File.WriteAllBytes(Path.Combine(root,"peer"),Protect(Encoding.UTF8.GetBytes(secret+name)));
                            token=secret;Device=name;
                        }
                        Write(s,"OK");Refresh();return;
                    }finally{Interlocked.Exchange(ref pairing,0);}
                }
                if(token==""||key!=token){Write(s,"DENIED");return;}
                modern=op=="GET4"||op=="BATCH";
                if(op=="PUT"||op=="BATCH"){
                  if(modern)Write(s,"OK");
                  do{
                    string id=null;
                    if(modern){
                        id=Read(s);if(id=="END")break;
                        Guid parsed;if(!Guid.TryParseExact(id,"N",out parsed))throw new InvalidDataException();
                    }
                    string name=Clean(Read(s));long len=long.Parse(Read(s));
                    lock(gate){
                        if(token!=key)return;
                        if(modern&&completed.Contains(id)){Write(s,"DONE");continue;}
                    }
                    if(len<0||len>Limit)throw new InvalidDataException();
                    active=true;
                    string tmp=Path.Combine(folder,Guid.NewGuid()+".part");
                    try{
                        using(var f=new FileStream(tmp,FileMode.CreateNew,FileAccess.Write,FileShare.None)){
                            Write(s,"OK");
                            Pump(s,f,len,"接收  "+name,key);
                        }
                        lock(gate){
                            if(key!=token)return;
                            var target=Path.Combine(folder,name);
                            for(int i=2;File.Exists(target)||Directory.Exists(target);i++)
                                target=Path.Combine(folder,Path.GetFileNameWithoutExtension(name)+" ("+i+")"+Path.GetExtension(name));
                            if(modern&&completed.Contains(id)){Write(s,"OK");active=false;continue;}
                            File.Move(tmp,target);name=Path.GetFileName(target);
                            if(modern){completed.Enqueue(id);if(completed.Count>256)completed.Dequeue();}
                        }
                        active=false;
                        Report("已接收  "+name,100);
                        if(Received!=null)Received(name);
                        Write(s,"OK");
                    }finally{if(File.Exists(tmp))File.Delete(tmp);}
                  }while(modern);
                }else if(op=="GET"||op=="GET4"){
                    lock(gate){
                        if(key!=token)return;
                        if(receiver!=null)receiver.Close();
                        receiver=c;
                    }
                    Write(s,"OK");Refresh();
                    while(receiver==c && token==key){
                        bool idle;
                        lock(gate)idle=Paused||files.Count==0||running!=null;
                        if(idle)wake.WaitOne(2500);
                        if(receiver!=c)return;
                        if(idle||!modern){Write(s,"PING");if(Read(s)!="OK")return;}
                        lock(gate){
                            if(receiver!=c||key!=token)return;
                            if(Paused||files.Count==0||running!=null)continue;
                            current=running=files.First.Value;files.RemoveFirst();
                        }
                        string path=current.Path;
                        active=true;Refresh();
                        var name=Path.GetFileName(path);
                        using(var f=File.OpenRead(path)){
                            if(f.Length>Limit)throw new InvalidDataException();
                            Write(s,(modern?"FILE4\n"+current.Id:"FILE")+"\n"+name+"\n"+f.Length);
                            var reply=modern?Read(s):"OK";
                            if(reply!="DONE"){
                                if(reply!="OK")throw new IOException();
                                Pump(f,s,f.Length,"发送  "+name,key);
                                if(Read(s)!="OK")throw new IOException();
                            }
                        }
                        lock(gate){ReleaseImage(path);current=null;running=null;}
                        wake.Set();active=false;Report("已发送  "+name,100);
                    }
                }
            }
        }catch(Exception e){
            if(active&&current==null)Report("接收中断，等待对方重试",0);
            if(current!=null){
                string message=null;
                lock(gate){
                    if(current.Epoch==epoch){
                        files.AddFirst(current);
                        Paused=!modern||++current.Retries>2||e is FileNotFoundException||e is UnauthorizedAccessException;
                        message=Paused?"发送暂停，文件已保留，点击重试":"发送中断，重新连接后将自动重试";
                    }else ReleaseImage(current.Path);
                    running=null;
                }
                if(message!=null)Report(message,0);
                wake.Set();
            }
        }finally{
            lock(gate){if(receiver==c)receiver=null;}
            c.Close();Refresh();
        }
    }
    void Pump(Stream src,Stream dest,long size,string label,string key){
        byte[] buf=new byte[131072];long done=0;long previous=0;var timer=System.Diagnostics.Stopwatch.StartNew();
        Report(label,0);
        while(done<size){
            if(key!=token)throw new IOException();
            int n=src.Read(buf,0,(int)Math.Min(buf.Length,size-done));if(n<=0)throw new EndOfStreamException();
            dest.Write(buf,0,n);done+=n;
            if(timer.ElapsedMilliseconds>=250){
                int pct=Math.Min(99,(int)(100*done/size));
                double rate=(done-previous)/timer.Elapsed.TotalSeconds;previous=done;timer.Restart();
                Report(String.Format("{0}%   {1:0.0} MB/s   剩余约 {2:0} 秒   ·   {3}",pct,rate/1000000,Math.Ceiling((size-done)/rate),label),pct);
            }
        }
    }
}
