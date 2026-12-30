# Windows 界面测试 · 生成设备菜单截图，核对主窗口和托盘菜单项数量
$ErrorActionPreference="Stop"
Set-Location $PSScriptRoot
$test=@"
    [DllImport("user32.dll")]
    static extern IntPtr SendMessage(IntPtr handle,int msg,IntPtr wParam,IntPtr lParam);
    string lastShell;
    [STAThread] static void Main(){try{Go();}catch(Exception err){for(var x=err;x!=null;x=x.InnerException)Console.WriteLine(x.GetType()+" "+x.Message);Environment.Exit(1);}} static void Go(){
        // The pipe worker may initialize the shared resources before the UI uses them.
        var worker=new Thread(delegate(){GC.KeepAlive(PipeName);});
        worker.Start();
        worker.Join();
        foreach(var brush in new[]{Ink,Secondary,LineColor,Paper}){
            if(!brush.CheckAccess()||!brush.IsFrozen)throw new Exception("Shared menu brush is thread-affine");
        }
        var app=new Application();
        var w=new LiteDrop();
        w.WindowStartupLocation=WindowStartupLocation.Manual;w.Left=-3500;w.Top=-3000;
        w.config=Path.Combine(Environment.CurrentDirectory,"uitest-"+Guid.NewGuid());w.folder=w.config;
        w.Start();w.Show();
        if(Environment.GetEnvironmentVariable("LITE_UI_ONLY")!="1"){w.ShellListener();
        var sample=Path.Combine(w.folder,"右键 发送 01.png");
        Forward(sample);
        for(int tick=0;tick<80&&w.lastShell==null;tick++){w.Dispatcher.Invoke(System.Windows.Threading.DispatcherPriority.Background,new Action(delegate{}));Thread.Sleep(10);}
        if(w.lastShell!=sample)throw new Exception("IPC path");
        w.Hide();
        Forward(null);
        w.Dispatcher.Invoke(DispatcherPriority.Background,new Action(delegate{}));
        if(!w.IsVisible)throw new Exception("Second launch did not restore the window");
        Console.WriteLine("PASS shell IPC, Unicode paths and second-launch restore");}
        w.RenderState("Xiaomi Pad 8",true,0);
        w.UpdateLayout();
        Action<string> render=delegate(string name){
            w.UpdateLayout();
            var bmp=new RenderTargetBitmap(466,354,96,96,PixelFormats.Pbgra32);
            bmp.Render(w.view);var png=new PngBitmapEncoder();png.Frames.Add(BitmapFrame.Create(bmp));using(var stream=File.Create(name))png.Save(stream);
        };
        render("home.png");
        Action<FrameworkElement,string> snap=delegate(FrameworkElement v,string file){
            v.UpdateLayout();
            var pic=new RenderTargetBitmap((int)Math.Ceiling(v.ActualWidth),(int)Math.Ceiling(v.ActualHeight),96,96,PixelFormats.Pbgra32);
            pic.Render(v);var enc=new PngBitmapEncoder();enc.Frames.Add(BitmapFrame.Create(pic));
            using(var stream=File.Create(file+".png"))enc.Save(stream);
        };
        var menu=w.BuildMenu(false,true,true);
        menu.Measure(new Size(600,600));menu.Arrange(new Rect(menu.DesiredSize));menu.UpdateLayout();
        snap(menu,"flyout");
        var preview=new DrawingVisual();
        using(var dc=preview.RenderOpen()){
            dc.DrawRectangle(new VisualBrush(w.view),null,new Rect(0,0,466,354));
            var layer=new RenderTargetBitmap((int)menu.ActualWidth,(int)menu.ActualHeight,96,96,PixelFormats.Pbgra32);
            layer.Render(menu);
            dc.DrawImage(layer,new Rect(161,32,menu.ActualWidth,menu.ActualHeight));
        }
        var combined=new RenderTargetBitmap(466,354,96,96,PixelFormats.Pbgra32);
        combined.Render(preview);
        var result=new PngBitmapEncoder();result.Frames.Add(BitmapFrame.Create(combined));
        using(var file=File.Create("home-menu.png"))result.Save(file);
        w.Devices();
        w.Dispatcher.Invoke(DispatcherPriority.Background,new Action(delegate{}));
        if(w.activeMenu==null||w.activeMenu.Items.Count!=2)throw new Exception("add devices");
        snap(w.activeMenu,"devices");
        w.activeMenu.IsOpen=false;
        w.ShowMenu(false);
        w.Dispatcher.Invoke(System.Windows.Threading.DispatcherPriority.Background,new Action(delegate{}));
        if(w.activeMenu==null||!w.activeMenu.IsOpen)throw new Exception("popup opening");
        w.activeMenu.IsOpen=false;
        var trayMenu=w.BuildMenu(true,false,false);
        trayMenu.Measure(new Size(600,600));trayMenu.Arrange(new Rect(trayMenu.DesiredSize));
        snap(trayMenu,"trayMenu");
        if(menu.Items.Count!=8||trayMenu.Items.Count!=7)throw new Exception("menu count");
        foreach(string kind in new[]{"ip","pair","forget"}){
            Window d=kind=="ip"?MakeDialog(w.view,"本机 IP 地址","DESKTOP   ·   选择与安卓设备同网段的地址。",null,null,new[]{"192.168.1.26","10.0.0.8"}):
                kind=="pair"?MakeDialog(w.view,"允许设备配对？","请核对 Xiaomi Pad 8 上的六位配对码。仅在两端一致时允许，配对后该设备可直接发送文件。","允许配对","028145",null):
                MakeDialog(w.view,"解除设备配对？","将解除与 Xiaomi Pad 8 的配对并清空等待队列。重新连接前，还需在安卓端解除配对。","解除配对",null,null);
            d.WindowStartupLocation=WindowStartupLocation.Manual;d.Left=-3500;d.Top=-3300;
            d.ContentRendered+=delegate{
                snap(d,kind);
                var content=(StackPanel)((Border)d.Content).Child;
                var foot=(StackPanel)content.Children[content.Children.Count-1];
                ((Button)foot.Children[kind=="pair"?1:0]).RaiseEvent(new RoutedEventArgs(Button.ClickEvent));
            };
            if((d.ShowDialog()==true)!=(kind=="pair"))throw new Exception("dialog result");
        }
        Console.WriteLine("PASS secondary menu rendering, IP, pair accept, unpair cancel");
        w.ShowStatus("48%   12.4 MB/s   剩余约 5 秒   ·   接收  测试文件",48);
        render("speed-win.png");
        w.server.Paused=true;w.UpdateState();
        if(!w.Btn("Retry").IsVisible)throw new Exception("retry missing");
        w.Btn("Retry").RaiseEvent(new RoutedEventArgs(Button.ClickEvent));
        if(w.server.Paused)throw new Exception("retry");
        w.RenderState("Xiaomi Pad 8",true,0);
        w.Btn("Gallery").RaiseEvent(new RoutedEventArgs(Button.ClickEvent));
        if(!w.Viewing||w.photos.Count!=0)throw new Exception("empty");
        w.Back();
        for(int i=0;i<5;i++){
            var file=Path.Combine(w.folder,"海岸日落_"+i+".jpg");
            using(var bmp=new System.Drawing.Bitmap(800,500))
            using(var g=System.Drawing.Graphics.FromImage(bmp)){
                var start=new[]{0x84a9d0,0x537d8d,0xc79595,0xb0bb9e,0x8784a2}[i];
                using(var brush=new System.Drawing.Drawing2D.LinearGradientBrush(new System.Drawing.Point(0,0),new System.Drawing.Point(0,350),System.Drawing.Color.FromArgb(start>>16,start>>8&255,start&255),System.Drawing.Color.PeachPuff))g.FillRectangle(brush,0,0,800,500);
                g.FillEllipse(System.Drawing.Brushes.LemonChiffon,400+24*i,120,88,88);
                g.FillPolygon(System.Drawing.Brushes.RosyBrown,new[]{new System.Drawing.Point(0,350),new System.Drawing.Point(290,280),new System.Drawing.Point(540,310),new System.Drawing.Point(800,210),new System.Drawing.Point(800,500),new System.Drawing.Point(0,500)});
                g.FillEllipse(System.Drawing.Brushes.DarkSlateGray,-600,260,1200,600);
                g.FillRectangle(System.Drawing.Brushes.SlateGray,0,370,800,130);
                bmp.Save(file,System.Drawing.Imaging.ImageFormat.Jpeg);
            }
        }
        w.Received("海岸日落_0.jpg");w.Received("海岸日落_2.jpg");
        if(w.batchCount!=2)throw new Exception("notification count");
        w.FlushReceived();w.OpenReceived(w.recent);
        if(!w.Txt("FileTitle").Text.EndsWith("_2.jpg"))throw new Exception("notification target");
        w.Back();
        w.OpenGallery();w.UpdateLayout();
        Action wait=delegate{
            for(int i=0;i<200;i++){w.Dispatcher.Invoke(System.Windows.Threading.DispatcherPriority.Background,new Action(delegate{}));if(w.El<Image>("Photo").Source!=null&&((Border)((Button)w.El<StackPanel>("Strip").Children[4]).Content).Child is Image && ((Image)((Border)((Button)w.El<StackPanel>("Strip").Children[4]).Content).Child).Source!=null)return;Thread.Sleep(10);}
            throw new Exception("photo load");
        };
        wait();render("viewer.png");
        w.Btn("Zoom").RaiseEvent(new RoutedEventArgs(Button.ClickEvent));
        if(w.scale!=2)throw new Exception("zoom");
        w.Btn("Next").RaiseEvent(new RoutedEventArgs(Button.ClickEvent));wait();
        if(w.index!=1||w.scale!=1)throw new Exception("next");
        ((Button)w.El<StackPanel>("Strip").Children[3]).RaiseEvent(new RoutedEventArgs(Button.ClickEvent));wait();
        if(w.index!=3)throw new Exception("thumb");
        w.Btn("Prev").RaiseEvent(new RoutedEventArgs(Button.ClickEvent));wait();
        if(w.index!=2)throw new Exception("prev");
        w.Btn("Back").RaiseEvent(new RoutedEventArgs(Button.ClickEvent));if(w.Viewing)throw new Exception("back");
        w.Btn("Hide").RaiseEvent(new RoutedEventArgs(Button.ClickEvent));
        if(w.IsVisible||!w.tray.Visible)throw new Exception("hide");
        if(w.taskbarCreated==0)throw new Exception("TaskbarCreated registration");
        w.tray.Visible=false;
        SendMessage(w.hwnd,w.taskbarCreated,IntPtr.Zero,IntPtr.Zero);
        for(int tick=0;tick<350&&!w.tray.Visible;tick++){
            w.Dispatcher.Invoke(DispatcherPriority.Background,new Action(delegate{}));
            Thread.Sleep(10);
        }
        if(!w.tray.Visible||w.trayRecovery.IsEnabled||w.IsVisible)throw new Exception("tray recovery");
        for(int i=0;i<20;i++){
            w.TrayClick(w.tray,new Forms.MouseEventArgs(Forms.MouseButtons.Left,1,0,0,0));
            w.Dispatcher.Invoke(DispatcherPriority.Background,new Action(delegate{}));
            if(!w.IsVisible||w.WindowState!=WindowState.Normal)throw new Exception("tray left click");
            w.Btn("Hide").RaiseEvent(new RoutedEventArgs(Button.ClickEvent));
        }
        Console.WriteLine("PASS TaskbarCreated recovery and 20 hide/restore cycles");
        w.TrayClick(w.tray,new Forms.MouseEventArgs(Forms.MouseButtons.Right,1,0,0,0));
        w.Dispatcher.Invoke(DispatcherPriority.Background,new Action(delegate{}));
        if(w.activeMenu==null||!w.activeMenu.IsOpen)throw new Exception("tray popup opening");
        var realTray=w.activeMenu;
        ((MenuItem)realTray.Items[0]).RaiseEvent(new RoutedEventArgs(MenuItem.ClickEvent));
        w.Dispatcher.Invoke(System.Windows.Threading.DispatcherPriority.Background,new Action(delegate{}));
        if(!w.IsVisible)throw new Exception("restore");
        w.Hover(true);w.Hover(false);w.RenderState("",false,0);w.ShowStatus("percent",45);
        var exitMenu=w.BuildMenu(true,false,false);
        ((MenuItem)exitMenu.Items[6]).RaiseEvent(new RoutedEventArgs(MenuItem.ClickEvent));
        w.Dispatcher.Invoke(System.Windows.Threading.DispatcherPriority.Background,new Action(delegate{}));
        if(w.IsVisible||!w.quitting)throw new Exception("exit");
        Console.WriteLine("PASS WPF states, tray, restore, exit");
    }
"@
$s=Get-Content src\Windows.cs -Raw
($s.Substring(0,$s.IndexOf('    [STAThread]'))+$test+$s.Substring($s.IndexOf('    static string Ips'))).Replace('server.Start(false)','/*UI only*/').Replace('        ShellListener();','        /* explicit test listener */').Replace('Post(()=>ShellSend(path));','Post(()=>lastShell=path);').Replace('"LiteDrop04."','"LiteDropTest."+Guid.NewGuid().ToString()').Replace('catch(Exception){Post(()=>ShowStatus','catch(Exception issue){Console.WriteLine(issue.Message);Post(()=>ShowStatus').Replace('registered=RegisterHotKey(hwnd,1,0x4003,0x53);','registered=true;') | Set-Content -Encoding utf8BOM WpfTest.cs
& C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe /nologo /lib:C:\Windows\Microsoft.NET\Framework64\v4.0.30319\WPF /r:PresentationCore.dll,PresentationFramework.dll,WindowsBase.dll,System.Xaml.dll /resource:src\Glass.xaml,Glass.xaml /win32icon:src\drop.ico WpfTest.cs src\Panels.cs src\Server.cs
if($LASTEXITCODE){throw 'compile failed'}
.\WpfTest.exe
if($LASTEXITCODE){throw 'test failed'}
