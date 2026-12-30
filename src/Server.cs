// Windows 传输服务 · 按设备分开发送队列，支持两台电脑直传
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
    readonly string root;
    public volatile string folder;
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
    class Peer {
        public string Name,Key,Host,Pin;
        public volatile bool Removed,Paused;
        public volatile TcpClient Receiver,Pull;
        public readonly LinkedList<Job> Files=new LinkedList<Job>();
        public readonly Queue<string> Completed=new Queue<string>();
        public readonly AutoResetEvent Wake=new AutoResetEvent(false);
        public int Epoch;
        public Job Running;
    }
    readonly List<Peer> peers=new List<Peer>();
    volatile Peer selected=new Peer();
    public string Device {get{return selected.Name??"";}}
    public bool Online {get{return selected.Receiver!=null;}}
    public bool Paused {get{return selected.Paused;} set{selected.Paused=value;}}
    public int Pending {get{lock(gate)return selected.Files.Count;}}
    public Action<string> Received;
    public void Retry(){
        lock(gate){
            var peer=selected;
            if(peer.Files.Count>0)peer.Files.First.Value.Retries=0;
            peer.Paused=false;
            peer.Wake.Set();
        }
        Refresh();
    }
    void EmptyQueue(Peer peer){
        peer.Epoch++;
        peer.Paused=false;
        foreach(var job in peer.Files)ReleaseImage(job.Path);
        peer.Files.Clear();
        peer.Wake.Set();
    }
    readonly Semaphore slots=new Semaphore(12,12);
    readonly X509Certificate2 cert;
    readonly string pin;
    int pairing;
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
        path=Path.Combine(root,"peers5");
        if(File.Exists(path)){
            foreach(string row in Encoding.UTF8.GetString(Load(path)).Split('\n')){
                if(row=="")continue;
                var fields=row.Split('\t');
                peers.Add(new Peer{Key=fields[0],Name=fields[1],Host=fields[2],Pin=fields[3]});
            }
        }else if(File.Exists(Path.Combine(root,"peer"))){
            string legacy=Encoding.UTF8.GetString(Load(Path.Combine(root,"peer")));
            peers.Add(new Peer{Key=legacy.Substring(0,64),Name=legacy.Substring(64)});
        }
        if(peers.Count>0)selected=peers[0];
    }
    void Persist(List<Peer> list){
        var rows=new StringBuilder();
        foreach(var p in list)rows.AppendLine(String.Join("\t",p.Key,p.Name,p.Host,p.Pin));
        string path=Path.Combine(root,"peers5");
        File.WriteAllBytes(path+".new",Protect(Encoding.UTF8.GetBytes(rows.ToString().Replace("\r",""))));
        if(File.Exists(path))File.Replace(path+".new",path,null);
        else File.Move(path+".new",path);
    }
    public string[] Devices(){
        lock(gate)return peers.ConvertAll(p=>p.Name).ToArray();
    }
    public string Label(string name){
        lock(gate){
            var p=peers.Find(item=>item.Name==name);
            if(p==null)return name;
            return (p==selected?"✓  ":"") + name + (p.Receiver!=null?" · 在线":" · 离线") +
                (p.Paused?" · 暂停":p.Files.Count>0?" · "+p.Files.Count:"");
        }
    }
    public void Select(string name){
        lock(gate){
            var peer=peers.Find(p=>p.Name==name);
            if(peer==null)throw new IOException("设备已移除");
            var list=new List<Peer>(peers);
            list.Remove(peer);
            list.Insert(0,peer);
            Persist(list);
            selected=peer;
        }
        Refresh();
    }
    void Register(Peer peer){
        lock(gate){
            if(!String.IsNullOrEmpty(peer.Pin)&&peers.Exists(p=>p.Pin==peer.Pin))throw new IOException("电脑已配对");
            string name=peer.Name;
            for(int i=2;peers.Exists(p=>p.Name==peer.Name);i++)peer.Name=name+" ("+i+")";
            var list=new List<Peer>(peers);
            if(list.Count>0){
                list.Remove(selected);
                list.Insert(0,selected);
            }
            list.Add(peer);
            Persist(list);
            peers.Add(peer);
            if(peers.Count==1)selected=peer;
        }
        if(!String.IsNullOrEmpty(peer.Pin))StartPull(peer);
        Refresh();
    }
    public void Forget(){
        lock(gate){
            var peer=selected;
            var list=new List<Peer>(peers);
            list.Remove(peer);
            Persist(list);
            peers.Remove(peer);
            peer.Removed=true;
            EmptyQueue(peer);
            if(peer.Receiver!=null)peer.Receiver.Close();
            if(peer.Pull!=null)peer.Pull.Close();
            selected=peers.Count>0?peers[0]:new Peer();
        }
        Refresh();
    }
    public void Add(string path,bool screenshot=false){
        AddFiles(new[]{path},screenshot);
    }
    public void AddFiles(string[] paths,bool screenshot=false){
        lock(gate){
            var peer=selected;
            if(peer.Key==null)throw new Exception("请先配对设备");
            foreach(string path in paths)if(new FileInfo(path).Length>Limit)throw new Exception("单个文件上限为 16 GB");
            foreach(string path in paths){
                if(screenshot)tempImages.Add(path);
                peer.Files.AddLast(new Job{Path=path,Epoch=peer.Epoch});
            }
            peer.Wake.Set();
        }
        Refresh();
    }
    public void Clear(){lock(gate)EmptyQueue(selected);Refresh();}
    public void ClearAll(){lock(gate)foreach(var peer in peers)EmptyQueue(peer);}
    static void Run(ThreadStart f){new Thread(f){IsBackground=true}.Start();}
    public void Start(bool local){
        StartOn(local?IPAddress.Loopback:IPAddress.Any);
    }
    IPAddress bindAddress;
    internal void StartOn(IPAddress addr){
        bindAddress=addr;
        var listener=new TcpListener(addr,Port);
        listener.Start(12);
        var udp=new UdpClient(new IPEndPoint(addr,Port));
        foreach(var peer in peers)if(!String.IsNullOrEmpty(peer.Pin))StartPull(peer);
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
    void ReceiveFile(Stream s,Peer peer,string id,string name,long len){
        Guid parsed;
        if(id!=null&&!Guid.TryParseExact(id,"N",out parsed))throw new InvalidDataException();
        lock(gate){
            if(peer.Removed)throw new IOException();
            if(id!=null&&peer.Completed.Contains(id)){Write(s,"DONE");return;}
        }
        if(len<0||len>Limit)throw new InvalidDataException();
        string destination=folder;
        string tmp=Path.Combine(destination,Guid.NewGuid()+".part");
        try{
            using(var f=new FileStream(tmp,FileMode.CreateNew,FileAccess.Write,FileShare.None)){
                Write(s,"OK");
                Pump(s,f,len,"接收  "+name,peer);
            }
            lock(gate){
                if(peer.Removed)throw new IOException();
                var target=Path.Combine(destination,name);
                for(int i=2;File.Exists(target)||Directory.Exists(target);i++)
                    target=Path.Combine(destination,Path.GetFileNameWithoutExtension(name)+" ("+i+")"+Path.GetExtension(name));
                if(id!=null&&peer.Completed.Contains(id)){Write(s,"OK");return;}
                File.Move(tmp,target);name=Path.GetFileName(target);
                if(id!=null){peer.Completed.Enqueue(id);if(peer.Completed.Count>256)peer.Completed.Dequeue();}
            }
            Report("已接收  "+name+"  ·  "+peer.Name,100);
            if(Received!=null)Received(Path.Combine(destination,name));
            Write(s,"OK");
        }finally{if(File.Exists(tmp))File.Delete(tmp);}
    }
    void Handle(TcpClient c){
        Peer peer=null;
        bool active=false,modern=false;Job current=null;
        try{
            using(c)using(var s=new SslStream(c.GetStream(),false)){
                c.NoDelay=true;c.ReceiveTimeout=10000;c.SendTimeout=15000;
                s.AuthenticateAsServer(cert,false,SslProtocols.Tls12,false);
                string op=Read(s),key=Read(s);
                if(op=="PAIR"||op=="DESKTOP"){
                    if(key.Length!=64||Interlocked.CompareExchange(ref pairing,1,0)!=0){Write(s,"BUSY");return;}
                    try{
                        var name=Clean(Read(s)); if(name.Length>60) return;
                        string remotePin=op=="DESKTOP"?Read(s):null;
                        if(remotePin!=null&&(!ValidPin(remotePin)||remotePin==pin))return;
                        lock(gate)if(remotePin!=null&&peers.Exists(p=>p.Pin==remotePin))return;
                        var h=Hash(Encoding.ASCII.GetBytes(pin+key+remotePin));
                        string code=(((uint)h[0]<<24 | (uint)h[1]<<16 | (uint)h[2]<<8 | h[3])%1000000).ToString("D6");
                        if(!Approve(name,code)){Write(s,"NO");return;}
                        var b=new byte[32];using(var rng=RandomNumberGenerator.Create())rng.GetBytes(b);
                        string secret=Hex(b);
                        Write(s,secret);if(Read(s)!="OK")return;
                        Register(new Peer{Key=secret,Name=name,Pin=remotePin,
                            Host=((IPEndPoint)c.Client.RemoteEndPoint).Address.ToString()});
                        Write(s,"OK");Refresh();return;
                    }finally{Interlocked.Exchange(ref pairing,0);}
                }
                lock(gate)peer=peers.Find(p=>p.Key==key);
                if(peer==null){Write(s,"DENIED");return;}
                modern=op=="GET4"||op=="BATCH";
                if(op=="PUT"||op=="BATCH"){
                  if(modern)Write(s,"OK");
                  do{
                    string id=null;
                    if(modern){
                        id=Read(s);if(id=="END")break;
                    }
                    string name=Clean(Read(s));long len=long.Parse(Read(s));
                    active=true;
                    ReceiveFile(s,peer,id,name,len);
                    active=false;
                  }while(modern);
                }else if(op=="GET"||op=="GET4"){
                    lock(gate){
                        if(peer.Removed)return;
                        if(peer.Receiver!=null)peer.Receiver.Close();
                        peer.Receiver=c;
                        if(!String.IsNullOrEmpty(peer.Pin))peer.Host=((IPEndPoint)c.Client.RemoteEndPoint).Address.ToString();
                    }
                    Write(s,"OK");Refresh();
                    while(peer.Receiver==c && !peer.Removed){
                        bool idle;
                        lock(gate)idle=peer.Paused||peer.Files.Count==0||peer.Running!=null;
                        if(idle)peer.Wake.WaitOne(2500);
                        if(peer.Receiver!=c)return;
                        if(idle||!modern){Write(s,"PING");if(Read(s)!="OK")return;}
                        lock(gate){
                            if(peer.Receiver!=c||peer.Removed)return;
                            if(peer.Paused||peer.Files.Count==0||peer.Running!=null)continue;
                            current=peer.Running=peer.Files.First.Value;peer.Files.RemoveFirst();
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
                                Pump(f,s,f.Length,"发送  "+name,peer);
                                if(Read(s)!="OK")throw new IOException();
                            }
                        }
                        lock(gate){ReleaseImage(path);current=null;peer.Running=null;}
                        peer.Wake.Set();active=false;Report("已发送  "+name+"  ·  "+peer.Name,100);
                    }
                }
            }
        }catch(Exception e){
            if(active&&current==null)Report("接收中断，等待对方重试",0);
            if(current!=null){
                string message=null;
                lock(gate){
                    if(current.Epoch==peer.Epoch){
                        peer.Files.AddFirst(current);
                        peer.Paused=!modern||++current.Retries>2||e is FileNotFoundException||e is UnauthorizedAccessException;
                        message=peer.Paused?"发送暂停，文件已保留，点击重试":"发送中断，重新连接后将自动重试";
                    }else ReleaseImage(current.Path);
                    peer.Running=null;
                }
                if(message!=null)Report(message,0);
                peer.Wake.Set();
            }
        }finally{
            lock(gate){if(peer!=null&&peer.Receiver==c)peer.Receiver=null;}
            c.Close();Refresh();
        }
    }
    void Pump(Stream src,Stream dest,long size,string label,Peer peer){
        byte[] buf=new byte[131072];long done=0;long previous=0;var timer=System.Diagnostics.Stopwatch.StartNew();
        Report(label,0);
        while(done<size){
            if(peer.Removed)throw new IOException();
            int n=src.Read(buf,0,(int)Math.Min(buf.Length,size-done));if(n<=0)throw new EndOfStreamException();
            dest.Write(buf,0,n);done+=n;
            if(timer.ElapsedMilliseconds>=250){
                int pct=Math.Min(99,(int)(100*done/size));
                double rate=(done-previous)/timer.Elapsed.TotalSeconds;previous=done;timer.Restart();
                Report(String.Format("{0}%   {1:0.0} MB/s   剩余约 {2:0} 秒   ·   {3}",pct,rate/1000000,Math.Ceiling((size-done)/rate),label),pct);
            }
        }
    }

    static bool ValidPin(string value){
        return System.Text.RegularExpressions.Regex.IsMatch(value,"^[0-9a-f]{64}$");
    }
    public static Dictionary<string,string> Nearby(){
        var found=new Dictionary<string,string>();
        using(var udp=new UdpClient(0)){
            udp.EnableBroadcast=true;
            udp.Client.ReceiveTimeout=200;
            var query=Encoding.ASCII.GetBytes("LITEDROP1?");
            udp.Send(query,query.Length,new IPEndPoint(IPAddress.Broadcast,Port));
            var timer=System.Diagnostics.Stopwatch.StartNew();
            while(timer.ElapsedMilliseconds<900){
                IPEndPoint from=null;
                try{
                    var reply=Encoding.UTF8.GetString(udp.Receive(ref from));
                    if(from.Port==Port&&reply.StartsWith("LITEDROP1 ")&&reply.Length<78)
                        found[from.Address.ToString()]=reply.Substring(10);
                }catch(SocketException e){if(e.SocketErrorCode!=SocketError.TimedOut)throw;}
            }
        }
        return found;
    }
    SslStream Connect(TcpClient client,string host,string expected,out string identity){
        var address=IPAddress.Parse(host);
        if(!bindAddress.Equals(IPAddress.Any))client.Client.Bind(new IPEndPoint(bindAddress,0));
        if(!client.ConnectAsync(address,Port).Wait(3500))throw new IOException("连接超时");
        client.NoDelay=true;
        client.ReceiveTimeout=15000;
        client.SendTimeout=15000;
        string actual=null;
        var stream=new SslStream(client.GetStream(),false,(sender,certificate,chain,errors)=>{
            if(certificate==null)return false;
            actual=Hex(Hash(certificate.GetRawCertData()));
            return actual!=pin&&(expected==null||actual==expected);
        });
        stream.AuthenticateAsClient(host,null,SslProtocols.Tls12,false);
        if(actual==null||actual==pin||(expected!=null&&actual!=expected))throw new IOException("设备身份不符");
        identity=actual;
        return stream;
    }
    public void PairComputer(string host,string name,Action<string> showCode){
        string remote;
        using(var c=new TcpClient())
        using(var s=Connect(c,host,null,out remote)){
            lock(gate)if(peers.Exists(p=>p.Pin==remote))throw new IOException("这台电脑已配对");
            c.ReceiveTimeout=75000;
            var bytes=new byte[32];
            using(var rng=RandomNumberGenerator.Create())rng.GetBytes(bytes);
            var nonce=Hex(bytes);
            var h=Hash(Encoding.ASCII.GetBytes(remote+nonce+pin));
            var code=(((uint)h[0]<<24|(uint)h[1]<<16|(uint)h[2]<<8|h[3])%1000000).ToString("D6");
            Write(s,"DESKTOP\n"+nonce+"\n"+Environment.MachineName+"\n"+pin);
            showCode(code);
            string secret=Read(s);
            if(!ValidPin(secret))throw new IOException("对方未接受配对");
            Write(s,"OK");
            if(Read(s)!="OK")throw new IOException("对方未确认");
            Register(new Peer{Key=secret,Name=Clean(name),Pin=remote,Host=host});
        }
    }
    // Each PC pulls its own incoming queue over a pinned GET4 connection.
    void StartPull(Peer peer){
        Run(delegate{
            int attempts=0;
            while(!peer.Removed){
                try{
                    string remote;
                    using(var c=new TcpClient()){
                        peer.Pull=c;
                        if(peer.Removed)return;
                        using(var s=Connect(c,peer.Host,peer.Pin,out remote)){
                            Write(s,"GET4\n"+peer.Key);
                            if(Read(s)!="OK")throw new IOException("对方已解除配对");
                            attempts=0;
                            while(!peer.Removed){
                                string op=Read(s);
                                if(op=="PING"){Write(s,"OK");continue;}
                                if(op!="FILE4")throw new InvalidDataException();
                                string id=Read(s);
                                string name=Clean(Read(s));
                                long size=long.Parse(Read(s));
                                ReceiveFile(s,peer,id,name,size);
                            }
                        }
                    }
                }catch(Exception e){
                    if(peer.Removed)return;
                    if(++attempts==1&&peer==selected&&e is IOException)Refresh();
                    if(attempts%5==0){
                        try{
                            foreach(var host in Nearby().Keys){
                                if(peer.Removed)break;
                                if(host==peer.Host)continue;
                                try{
                                    string remote;
                                    using(var probe=new TcpClient())
                                    using(Connect(probe,host,peer.Pin,out remote))peer.Host=host;
                                    break;
                                }catch(IOException){}catch(SocketException){}catch(AuthenticationException){}catch(AggregateException){}
                            }
                        }catch(SocketException){}
                    }
                    Thread.Sleep(Math.Min(10,attempts)*1000);
                }finally{peer.Pull=null;}
            }
        });
    }
}
