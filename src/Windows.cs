// Windows 主窗口 · 接收文字后可查看复制，看图时可用 Ctrl+C 复制
using System;
using System.IO;
using System.Windows;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Markup;
using System.Windows.Media.Imaging;
using System.Net.Sockets;
using System.Diagnostics;
using System.Threading;
using System.IO.Pipes;
using System.Security.Principal;
using Microsoft.Win32;
using System.Windows.Threading;
using System.Runtime.InteropServices;
using System.Collections.Generic;
using Forms=System.Windows.Forms;

[assembly: System.Reflection.AssemblyFileVersion("0.5.0.0")]

partial class LiteDrop:Window {
    [DllImport("user32.dll",CharSet=CharSet.Unicode)]
    static extern int RegisterWindowMessage(string name);
    readonly int taskbarCreated=RegisterWindowMessage("TaskbarCreated");
    readonly DispatcherTimer trayRecovery=new DispatcherTimer{Interval=TimeSpan.FromSeconds(2)};
    [DllImport("user32.dll")] static extern bool RegisterHotKey(IntPtr hwnd,int id,uint modifiers,uint vk);
    [DllImport("user32.dll")] static extern bool UnregisterHotKey(IntPtr hwnd,int id);
    string folder=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyPictures),"轻传");
    string config=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"LiteDropV1");
    DropServer server;
    Forms.NotifyIcon tray;
    volatile bool quitting;
    bool registered;
    IntPtr hwnd;
    Grid view;
    T El<T>(string n) where T:FrameworkElement{return (T)view.FindName(n);}
    TextBlock Txt(string n){return El<TextBlock>(n);}
    Button Btn(string n){return El<Button>(n);}
    void Bind(string name,Action action){Btn(name).Click+=delegate{Safe(action);};}
    void Safe(Action a){try{a();}catch(Exception ex){ShowStatus(ex.Message,0);if(!IsVisible)Notify(ex.Message);}}
    void Post(Action f){if(!Dispatcher.HasShutdownStarted)Dispatcher.BeginInvoke(f);}
    void BringUp(){
        if(quitting)return;
        if(dialog!=null){dialog.Activate();return;}
        if(activeMenu!=null)activeMenu.IsOpen=false;
        if(!IsVisible)Show();
        if(WindowState==WindowState.Minimized)WindowState=WindowState.Normal;
        Activate();
    }
    bool updatingIp;
    void UpdateIp(){
        if(updatingIp)return;
        updatingIp=true;
        ThreadPool.QueueUserWorkItem(delegate{
            string tip="查看 IP 地址";
            try{tip=MainIp()+"  ·  "+tip;}
            catch(System.ComponentModel.Win32Exception){/* Network adapters may be changing. */}
            Post(delegate{
                updatingIp=false;
                Btn("Badge").ToolTip=tip;
            });
        });
    }
    const string Verb=@"Software\Classes\*\shell\LiteDrop.Send";
    static string Command(){return "\""+Forms.Application.ExecutablePath+"\" --send \"%1\"";}
    static bool HasMenu(){
        using(var k=Registry.CurrentUser.OpenSubKey(Verb+@"\command"))return k!=null&&String.Equals(k.GetValue("") as string,Command(),StringComparison.OrdinalIgnoreCase);
    }
    void ToggleMenu(){
        if(HasMenu()){
            using(var k=Registry.CurrentUser.OpenSubKey(Verb,true)){
                k.DeleteSubKey("command");
            }
            Registry.CurrentUser.DeleteSubKey(Verb);
            ShowStatus("已关闭文件右键发送",0);
        }else{
            using(var k=Registry.CurrentUser.CreateSubKey(Verb)){
                k.SetValue("","通过轻传发送");
                k.SetValue("Icon","\""+Forms.Application.ExecutablePath+"\",0");
                k.SetValue("MultiSelectModel","Document");
                using(var sub=k.CreateSubKey("command"))sub.SetValue("",Command());
            }
            ShowStatus("已开启右键发送，请保留程序当前位置",0);
        }
    }
    static readonly string PipeName="LiteDrop04."+WindowsIdentity.GetCurrent().User.Value+"."+Process.GetCurrentProcess().SessionId;
    static void Forward(string path){
        using(var p=new NamedPipeClientStream(".",PipeName,PipeDirection.InOut,PipeOptions.None,TokenImpersonationLevel.Identification)){
            p.Connect(4000);
            // A second launch sends an empty message to restore the resident window.
            var data=System.Text.Encoding.UTF8.GetBytes(path??"");
            if(data.Length>32768)throw new IOException();
            var writer=new BinaryWriter(p);
            writer.Write(data.Length);writer.Write(data);writer.Flush();
            if(p.ReadByte()!=1)throw new IOException();
        }
    }
    static NamedPipeServerStream CreatePipe(){
        var acl=new PipeSecurity();
        acl.SetAccessRuleProtection(true,false);
        acl.AddAccessRule(new PipeAccessRule(WindowsIdentity.GetCurrent().User,PipeAccessRights.FullControl,System.Security.AccessControl.AccessControlType.Allow));
        return new NamedPipeServerStream(PipeName,PipeDirection.InOut,1,PipeTransmissionMode.Byte,PipeOptions.None,4096,4096,acl);
    }
    void ShellListener(){
        var listener=new Thread(delegate(){
            try{
                using(var pipe=CreatePipe()){
                    while(!quitting){
                        pipe.WaitForConnection();
                        try{
                            var r=new BinaryReader(pipe);int size=r.ReadInt32();
                            if(size==0){
                                Post(()=>Safe(BringUp));
                                pipe.WriteByte(1);
                                pipe.Flush();
                            }else if(size>0&&size<=32768){
                                var data=r.ReadBytes(size);
                                if(data.Length==size){
                                    string path=System.Text.Encoding.UTF8.GetString(data);
                                    Post(()=>ShellSend(path));pipe.WriteByte(1);pipe.Flush();
                                }
                            }
                        }catch(IOException){}finally{if(pipe.IsConnected)pipe.Disconnect();}
                    }
                }
            }catch(Exception){Post(()=>ShowStatus("右键发送服务不可用，请重启轻传",0));}
        });
        listener.IsBackground=true;listener.Start();
    }
    void ShellSend(string path){
        Safe(delegate{
            if(server.Device==""){BringUp();throw new Exception("请先选择设备，再右键发送");}
            if(!Path.IsPathRooted(path)||path.StartsWith(@"\\")||!File.Exists(path))throw new Exception("请选择本机文件");
            Add(new[]{path});
        });
    }
    void Quit(){quitting=true;Close();}
    void Hover(bool on){
        El<Border>("Zone").BorderBrush=on?Brushes.Black:Brushes.White;
        Txt("DropTitle").Text=on?"松开即可发送":"选择文件";
    }
    public LiteDrop(){
        Title="轻传";WindowStyle=WindowStyle.None;ResizeMode=ResizeMode.NoResize;
        AllowsTransparency=true;Background=Brushes.Transparent;WindowStartupLocation=WindowStartupLocation.CenterScreen;
        using(var s=typeof(LiteDrop).Assembly.GetManifestResourceStream("Glass.xaml"))view=(Grid)XamlReader.Load(s);
        double scale=Math.Min(1,Math.Min((SystemParameters.WorkArea.Height-16)/view.Height,(SystemParameters.WorkArea.Width-16)/view.Width));
        Width=Math.Ceiling(view.Width*scale);Height=Math.Ceiling(view.Height*scale);
        Content=new Viewbox{Child=view};
        El<Grid>("Title").MouseLeftButtonDown+=delegate(object o,MouseButtonEventArgs e){if(e.ButtonState==MouseButtonState.Pressed)DragMove();};
        Bind("Min",()=>WindowState=WindowState.Minimized);Bind("Hide",Hide);Bind("More",More);
        Bind("Choose",Choose);Bind("Clip",ClipboardSend);Bind("Folder",OpenFolder);SetupViewer();Bind("Badge",Devices);
        Bind("Retry",delegate{server.Retry();ShowStatus("已重新加入发送队列",0);});
        Bind("Clear",delegate{server.Clear();ShowStatus("已清空等待中的文件",0);});

        AllowDrop=true;
        PreviewDragOver+=delegate(object o,DragEventArgs e){bool ok=e.Data.GetDataPresent(DataFormats.FileDrop);e.Effects=ok?DragDropEffects.Copy:DragDropEffects.None;Hover(ok);e.Handled=true;};
        PreviewDragLeave+=delegate{Hover(false);};
        PreviewDrop+=delegate(object o,DragEventArgs e){Hover(false);Safe(()=>Add((string[])e.Data.GetData(DataFormats.FileDrop)));e.Handled=true;};
        PreviewKeyDown+=delegate(object o,KeyEventArgs e){if(Keyboard.Modifiers==ModifierKeys.Control&&e.Key==Key.V){Safe(ClipboardSend);e.Handled=true;}};
        Closing+=delegate(object o,System.ComponentModel.CancelEventArgs e){if(!quitting){e.Cancel=true;Hide();}};
        Closed+=delegate{trayRecovery.Stop();if(server!=null)server.ClearAll();if(registered)UnregisterHotKey(hwnd,1);if(tray!=null)tray.Dispose();};
        Activated+=delegate{UpdateIp();};
    }
    void Start(){
        hwnd=new WindowInteropHelper(this).EnsureHandle();
        HwndSource.FromHwnd(hwnd).AddHook(Hook);
        string saved=Path.Combine(config,"receive-folder");
        if(File.Exists(saved)){
            string path=File.ReadAllText(saved);
            if(Directory.Exists(path))folder=path;
        }
        server=new DropServer(config,folder);
        server.Report=(s,v)=>Post(delegate{ShowStatus(s,v);});
        server.Refresh=()=>Post(UpdateState);
        server.Received=name=>Post(()=>Received(name));
        Txt("Status").MouseLeftButtonUp+=delegate{if(recent!=null)Safe(()=>OpenReceived(recent));};
        server.Approve=(name,code)=>Dispatcher.Invoke(new Func<bool>(delegate{
            BringUp();
            return Ask("允许设备配对？","请核对 "+name+" 上的六位配对码。仅在两端一致时允许，配对后该设备可直接发送文件。","允许配对",code);
        }));
        server.Start(false);
        ShellListener();
        tray=new Forms.NotifyIcon{Icon=System.Drawing.Icon.ExtractAssociatedIcon(Forms.Application.ExecutablePath),Text="轻传",Visible=true};
        tray.MouseClick+=TrayClick;
        tray.BalloonTipClicked+=delegate{Post(()=>Safe(()=>OpenReceived(balloonFile)));};
        trayRecovery.Tick+=delegate{
            trayRecovery.Stop();
            if(quitting)return;
            // NotifyIcon already retries immediately. Retry once more after Explorer settles.
            tray.Visible=false;
            tray.Visible=true;
        };
        batchTimer.Tick+=delegate{FlushReceived();};
        registered=RegisterHotKey(hwnd,1,0x4003,0x53);
        if(!registered)Btn("Clip").ToolTip="窗口内 Ctrl + V";
        UpdateState();ShowStatus("",0);
    }
    void TrayClick(object sender,Forms.MouseEventArgs e){
        if(e.Button==Forms.MouseButtons.Left)Post(()=>Safe(BringUp));
        else if(e.Button==Forms.MouseButtons.Right)Post(()=>Safe(()=>ShowMenu(true)));
    }
    IntPtr Hook(IntPtr w,int msg,IntPtr p,IntPtr l,ref bool handled){
        if(taskbarCreated!=0&&msg==taskbarCreated&&!quitting){
            trayRecovery.Stop();
            trayRecovery.Start();
        }
        if(msg==0x312&&p.ToInt32()==1){Safe(ClipboardSend);handled=true;}return IntPtr.Zero;
    }
    void RenderState(string device,bool on,int count){
        bool paired=device!="";
        Txt("State").Text=paired?device:"等待首次配对";
        Txt("Hint").Text=paired?(on?"":"等待对方连接"):"在对方设备选择 "+Environment.MachineName;
        El<System.Windows.Shapes.Ellipse>("Dot").Fill=on?new SolidColorBrush(Color.FromRgb(30,184,119)):Brushes.SlateGray;
        Btn("Clear").Visibility=count>0?Visibility.Visible:Visibility.Collapsed;
        Btn("Clear").Content="清空队列  ("+count+")";
    }
    void UpdateState(){
        RenderState(server.Device==""?"":server.Device+"  ▾",server.Online,server.Pending);
        Btn("Retry").Visibility=server.Paused?Visibility.Visible:Visibility.Collapsed;
        if(server.Paused)Txt("Hint").Text="";
        else if(server.Devices().Length>1)Txt("Hint").Text=server.Online?"切换设备":"离线 · 切换设备";
    }
    string recent,balloonFile,batchFile;
    int batchCount;
    readonly DispatcherTimer batchTimer=new DispatcherTimer{Interval=TimeSpan.FromMilliseconds(650)};
    static bool IsImage(string name){
        return System.Text.RegularExpressions.Regex.IsMatch(Path.GetExtension(name),@"^\.(png|jpg|jpeg|jfif|webp|bmp|gif|heic|heif|tif|tiff|avif)$",System.Text.RegularExpressions.RegexOptions.IgnoreCase);
    }
    static bool IsTextNote(string path){
        return Path.GetFileName(path).StartsWith("轻传文字_")&&path.EndsWith(".txt")&&
            File.Exists(path)&&new FileInfo(path).Length<=1048576;
    }
    void Received(string name){
        recent=batchFile=Path.Combine(folder,name);
        Txt("Status").Cursor=Cursors.Hand;
        if(IsTextNote(recent))Txt("Status").Text="已接收文字  ·  点击查看并复制";
        Txt("Status").ToolTip=IsTextNote(recent)?"点击查看并复制文字":IsImage(name)?"点击查看图片":"点击打开接收文件夹";
        batchCount++;batchTimer.Stop();batchTimer.Start();
    }
    void FlushReceived(){
        batchTimer.Stop();if(batchCount==0)return;
        if(!IsVisible||WindowState==WindowState.Minimized){
            string title=batchCount==1?"已接收 "+Path.GetFileName(batchFile):"已接收 "+batchCount+" 个文件";
            Notify(title+(IsTextNote(batchFile)?"，点击查看文字":IsImage(batchFile)?"，点击查看图片":"，点击打开文件夹"),batchFile);
        }
        batchFile=null;batchCount=0;
    }
    void OpenReceived(string path){
        BringUp();
        if(path==null)return;
        if(IsTextNote(path)){
            string value=File.ReadAllText(path);
            if(Ask("收到文字",value.Length>260?value.Substring(0,260)+"…":value,"复制文字")){
                Clipboard.SetText(value);
                ShowStatus("已复制文字",0);
            }
            return;
        }
        if(!File.Exists(path)||!IsImage(path)){OpenFolder();return;}
        LoadGallery(path);
    }
    void ShowStatus(string s,int v){
        if(v==100&&IsVisible){
            var animation=new System.Windows.Media.Animation.DoubleAnimation(.25,1,TimeSpan.FromMilliseconds(210));
            Txt("Status").BeginAnimation(OpacityProperty,animation);
        }
        recent=null;Txt("Status").Cursor=Cursors.Arrow;
        Txt("Status").Text=s;Txt("Status").ToolTip=s;
        bool progress=v>0&&v<100;
        El<Border>("Track").Visibility=progress?Visibility.Visible:Visibility.Collapsed;
        
        El<Border>("Fill").Width=435*v/100.0;
        if(!IsVisible&&((v==100&&!s.StartsWith("已接收"))||s.Contains("中断")||s.Contains("暂停")))Notify(s);
    }
    void Forget(){
        string selected=server.Device;
        if(Ask("解除设备配对？","将解除与 "+selected+" 的配对并清空等待队列。重新连接前，还需在安卓端解除配对。","解除配对")){
            if(server.Device!=selected)throw new IOException("设备已切换，请重新确认");
            server.Forget();ShowStatus("已解除配对",0);
        }
    }
    void Choose(){var d=new Microsoft.Win32.OpenFileDialog{Multiselect=true,Title="发送到 "+server.Device};if(d.ShowDialog(this)==true)Add(d.FileNames);}
    readonly List<string> photos=new List<string>();
    int index;
    volatile int version;
    double scale=1,dx,dy;
    Point last;
    bool Viewing {get{return El<Grid>("Viewer").Visibility==Visibility.Visible;}}
    void SetupViewer(){
        Bind("Gallery",OpenGallery);Bind("Back",Back);Bind("ExitPhoto",Back);
        Bind("Next",()=>SelectImage(index+1));Bind("Prev",()=>SelectImage(index-1));
        Bind("Zoom",()=>ZoomTo(scale==1?2:1,0,0));
        Bind("Locate",delegate{
            if(photos.Count==0||!File.Exists(photos[index]))OpenFolder();
            else Process.Start("explorer.exe","/select,\""+photos[index]+"\"");
        });
        El<Grid>("PhotoTitle").MouseLeftButtonDown+=delegate{DragMove();};
        PreviewKeyDown+=delegate(object o,KeyEventArgs e){
            if(!Viewing)return;
            if(e.Key==Key.C&&Keyboard.Modifiers==ModifierKeys.Control){
                Safe(delegate{
                    var image=El<Image>("Photo").Source as BitmapSource;
                    if(image!=null)Clipboard.SetImage(image);
                });
            }
            else if(e.Key==Key.Left)SelectImage(index-1);
            else if(e.Key==Key.Right)SelectImage(index+1);
            else if(e.Key==Key.Escape)Back();
            else return;
            e.Handled=true;
        };
        var box=El<Border>("Canvas");
        box.MouseWheel+=delegate(object o,MouseWheelEventArgs e){
            Point p=e.GetPosition(box);ZoomTo(scale*Math.Pow(1.25,e.Delta/120.0),p.X-box.ActualWidth/2,p.Y-box.ActualHeight/2);
        };
        box.MouseLeftButtonDown+=delegate(object o,MouseButtonEventArgs e){
            last=e.GetPosition(box);
            if(e.ClickCount==2)ZoomTo(scale==1?2:1,0,0);
            else if(scale>1)box.CaptureMouse();
        };
        box.MouseMove+=delegate(object o,MouseEventArgs e){
            if(!box.IsMouseCaptured)return;
            Point p=e.GetPosition(box);dx+=p.X-last.X;dy+=p.Y-last.Y;last=p;ZoomTo(scale,0,0);
        };
        box.MouseLeftButtonUp+=delegate{box.ReleaseMouseCapture();};
    }
    void ZoomTo(double value,double x,double y){
        double next=Math.Min(12,Math.Max(1,value));
        dx=x-(x-dx)*next/scale;dy=y-(y-dy)*next/scale;scale=next;
        if(scale==1)dx=dy=0;
        var img=El<Image>("Photo");var box=El<Border>("Canvas");
        double width=box.ActualWidth,height=box.ActualHeight;
        if(img.Source!=null){
            double fit=Math.Min(width/img.Source.Width,height/img.Source.Height);
            double maxX=Math.Max(0,(img.Source.Width*fit*scale-width)/2);
            double maxY=Math.Max(0,(img.Source.Height*fit*scale-height)/2);
            dx=Math.Max(-maxX,Math.Min(dx,maxX));dy=Math.Max(-maxY,Math.Min(dy,maxY));
        }
        img.RenderTransform=new MatrixTransform(scale,0,0,scale,dx,dy);
        box.Cursor=scale>1?Cursors.Hand:Cursors.Arrow;
    }
    void Back(){
        version++;El<Grid>("Viewer").Visibility=Visibility.Collapsed;
        El<Grid>("Home").Visibility=Visibility.Visible;El<Image>("Photo").Source=null;El<StackPanel>("Strip").Children.Clear();
    }
    void OpenGallery(){LoadGallery(null);}
    void LoadGallery(string focus){
        Directory.CreateDirectory(folder);
        var files=new List<FileInfo>();
        foreach(var f in new DirectoryInfo(folder).EnumerateFiles())
            if(IsImage(f.Name))files.Add(f);
        files.Sort((a,b)=>b.LastWriteTimeUtc.CompareTo(a.LastWriteTimeUtc));
        photos.Clear();foreach(var f in files)photos.Add(f.FullName);
        El<Grid>("Home").Visibility=Visibility.Collapsed;El<Grid>("Viewer").Visibility=Visibility.Visible;
        SelectImage(focus==null?0:Math.Max(0,photos.IndexOf(focus)));
    }
    static BitmapSource Decode(string path,int size){
        try{
            using(var f=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.ReadWrite|FileShare.Delete)){
                var frame=BitmapFrame.Create(f,BitmapCreateOptions.DelayCreation,BitmapCacheOption.None);
                int w=frame.PixelWidth,h=frame.PixelHeight,orientation=1;
                try{
                    var meta=frame.Metadata as BitmapMetadata;
                    if(meta!=null&&meta.ContainsQuery("/app1/ifd/{ushort=274}"))orientation=Convert.ToInt32(meta.GetQuery("/app1/ifd/{ushort=274}"));
                }catch(NotSupportedException){}
                f.Position=0;
                var img=new BitmapImage();img.BeginInit();img.CacheOption=BitmapCacheOption.OnLoad;img.StreamSource=f;
                if(w>=h)img.DecodePixelWidth=Math.Min(size,w);else img.DecodePixelHeight=Math.Min(size,h);
                if(orientation==6)img.Rotation=Rotation.Rotate90;
                if(orientation==3)img.Rotation=Rotation.Rotate180;
                if(orientation==8)img.Rotation=Rotation.Rotate270;
                img.EndInit();img.Freeze();return img;
            }
        }catch(Exception){return null;}
    }
    void SelectImage(int n){
        if(!Viewing)return;
        int total=photos.Count;
        if(total>0&&(n<0||n>=total))return;
        int v=++version;index=n;
        Btn("Prev").IsEnabled=n>0;Btn("Next").IsEnabled=n+1<total;Btn("Zoom").IsEnabled=false;
        Txt("FileTitle").Text=total==0?"查看图片":Path.GetFileName(photos[n]);
        Txt("FileTitle").ToolTip=Txt("FileTitle").Text;
        Txt("Index").Text=total==0?"":(n+1)+" / "+total;
        var strip=El<StackPanel>("Strip");strip.Children.Clear();
        El<Image>("Photo").Source=null;ZoomTo(1,0,0);
        Txt("Message").Text=total==0?"还没有收到图片\n\n收到的图片会显示在这里":"正在载入…";
        if(total==0)return;
        int start=Math.Max(0,Math.Min(total-5,n-2));
        var targets=new List<Image>();
        for(int j=start;j<Math.Min(total,start+5);j++){
            int k=j;
            var tile=new Image{Width=44,Height=39,Stretch=Stretch.UniformToFill};
            var border=new Border{BorderThickness=new Thickness(1),BorderBrush=k==n?Brushes.Black:Brushes.Transparent,Padding=new Thickness(2),CornerRadius=new CornerRadius(5),Child=tile,Background=Brushes.WhiteSmoke};
            var button=new Button{Content=border,ToolTip=Path.GetFileName(photos[k]),Padding=new Thickness(1)};
            button.Click+=delegate{SelectImage(k);};strip.Children.Add(button);targets.Add(tile);
        }
        var paths=photos.GetRange(start,targets.Count);
        ThreadPool.QueueUserWorkItem(delegate{
            if(v!=version)return;
            var source=Decode(paths[n-start],3840);
            Post(delegate{
                if(v!=version)return;
                El<Image>("Photo").Source=source;Btn("Zoom").IsEnabled=source!=null;
                Txt("Message").Text=source==null?"无法预览，请检查文件或系统解码器":"";
            });
            for(int i=0;i<targets.Count&&v==version;i++){
                int k=i;var small=Decode(paths[k],110);
                Post(delegate{if(v==version)targets[k].Source=small;});
            }
        });
    }

    [STAThread]static void Main(string[] args){
        string path=args.Length==2&&args[0]=="--send"?args[1]:null;
        bool first;using(var m=new Mutex(true,@"Local\LiteDropV1",out first)){
            if(!first){
                if(args.Length==1&&args[0]=="--tray")return;
                try{Forward(path);}catch(Exception){Notice("无法连接轻传","请从托盘退出旧版，再启动新版。");}
                return;
            }
            try{
                var app=new Application();
                var win=new LiteDrop();
                win.Start();
                if(path!=null)win.Loaded+=delegate{win.ShellSend(path);};
                if(args.Length==1&&args[0]=="--tray"){app.MainWindow=win;app.Run();}
                else app.Run(win);
            }catch(Exception e){Notice("无法启动轻传",e.GetBaseException().Message);}
        }
    }
    static string Ips(){
        var a=new List<string>();
        foreach(var nic in System.Net.NetworkInformation.NetworkInterface.GetAllNetworkInterfaces()){
            if(nic.OperationalStatus!=System.Net.NetworkInformation.OperationalStatus.Up||nic.NetworkInterfaceType==System.Net.NetworkInformation.NetworkInterfaceType.Loopback)continue;
            foreach(var u in nic.GetIPProperties().UnicastAddresses)
                if(u.Address.AddressFamily==AddressFamily.InterNetwork&&!u.Address.ToString().StartsWith("169.254."))a.Add(u.Address.ToString());
        }
        a.Sort((x,y)=>Rank(x).CompareTo(Rank(y)));return string.Join("   ",a.ToArray());
    }
    static int Rank(string addr){return addr.StartsWith("192.168.")?0:addr.StartsWith("10.")?1:2;}
    string MainIp(){var ips=Ips().Split(' ');return Environment.MachineName+"   ·   "+ips[0]+(ips.Length>1?"    查看全部 IP ›":"");}
    void Notify(string message,string path=null){
        balloonFile=path;
        if(tray!=null)tray.ShowBalloonTip(3000,"轻传",message.Length>210?message.Substring(0,210)+"…":message,Forms.ToolTipIcon.Info);
    }
    void OpenFolder(){Directory.CreateDirectory(folder);Process.Start("explorer.exe","\""+folder+"\"");}
    void Add(string[] files){
        if(files==null||files.Length==0)return;
        foreach(var path in files)if(!File.Exists(path))throw new Exception("请选择文件，暂不支持整个文件夹");
        server.AddFiles(files);
        string msg="已加入 "+files.Length+" 个文件"+(server.Online?"":"，等待对方连接");
        ShowStatus(msg,0);if(!IsVisible&&!server.Online)Notify(msg);
    }
    void ClipboardSend(){
        if(server.Device=="")throw new Exception("请先配对设备");
        if(Forms.Clipboard.ContainsFileDropList()){
            var col=Forms.Clipboard.GetFileDropList();var a=new string[col.Count];col.CopyTo(a,0);Add(a);return;
        }
        if(Forms.Clipboard.ContainsImage()){
            using(var im=Forms.Clipboard.GetImage()){
                var path=Path.Combine(config,"截图_"+DateTime.Now.ToString("yyyyMMdd_HHmmss_fff")+"_"+Guid.NewGuid().ToString("N").Substring(0,6)+".png");
                im.Save(path,System.Drawing.Imaging.ImageFormat.Png);
                try{server.Add(path,true);}catch{File.Delete(path);throw;}
                ShowStatus("截图已加入队列",0);
                if(!IsVisible&&!server.Online)Notify("截图已排队，等待对方连接");
            }
            return;
        }
        if(Forms.Clipboard.ContainsText()){
            var path=Path.Combine(config,"轻传文字_"+Guid.NewGuid().ToString("N")+".txt");
            try{
                File.WriteAllText(path,Forms.Clipboard.GetText());
                server.Add(path,true);
            }catch{File.Delete(path);throw;}
            ShowStatus("文字已加入队列  ·  "+server.Device,0);
            return;
        }
        throw new Exception("请先复制图片、文字或文件");
    }
}
