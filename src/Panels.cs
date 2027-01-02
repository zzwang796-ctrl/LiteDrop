// Windows 菜单与设置 · 添加电脑、选择接收文件夹和设置开机静默启动
using System;
using Forms=System.Windows.Forms;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Media;
using System.Windows.Input;
using System.Windows.Threading;

partial class LiteDrop {
    // The shell listener can initialize this type on a worker thread.
    static Brush FrozenBrush(byte red,byte green,byte blue){
        var brush=new SolidColorBrush(Color.FromRgb(red,green,blue));
        brush.Freeze();
        return brush;
    }
    static readonly Brush Ink=FrozenBrush(25,27,31);
    static readonly Brush Secondary=FrozenBrush(100,106,115);
    static readonly Brush LineColor=FrozenBrush(223,226,230);
    static readonly Brush Paper=FrozenBrush(245,246,248);
    const string NetworkIcon="M3 2 H17 Q19 2 19 4 V13 Q19 15 17 15 H3 Q1 15 1 13 V4 Q1 2 3 2 M10 15 V18 M6 18 H14 M5 11 H8";
    const string PointerIcon="M3 2 L18 9 12 11 16 17 13 19 9 13 5 17 Z";
    const string UnlinkIcon="M8 5 L10 3 Q14 -1 18 3 Q21 6 17 10 L15 12 M5 8 L3 10 Q-1 14 3 18 Q6 21 10 17 L12 15 M2 2 L18 18";
    const string OffIcon="M10 1 V9 M5 4 A8 8 0 1 0 15 4";
    const string HomeIcon="M3 2 H17 Q19 2 19 4 V16 Q19 18 17 18 H3 Q1 18 1 16 V4 Q1 2 3 2 M1 7 H19";
    const string PlusIcon="M2 10 H18 M10 2 V18";
    const string ClipIcon="M6 3H3Q1 3 1 5V17Q1 19 3 19H15Q17 19 17 17V5Q17 3 15 3H12 M6 1H12V5H6Z M5 10H13 M5 14H10";
    const string FolderIcon="M1 4 Q1 2 3 2 H8 L11 5 H17 Q19 5 19 7 V15 Q19 17 17 17 H3 Q1 17 1 15 Z M1 8 H19";
    const string CrossIcon="M4 4 L16 16 M16 4 L4 16";
    static FrameworkElement Mark(string data){
        var path=new System.Windows.Shapes.Path{
            Data=Geometry.Parse(data),Stroke=Ink,StrokeThickness=1.55,Width=20,Height=20,
            StrokeLineJoin=PenLineJoin.Round,StrokeStartLineCap=PenLineCap.Round,StrokeEndLineCap=PenLineCap.Round
        };
        return new Viewbox{Width=18,Height=18,Child=path};
    }
    static Border Switch(bool enabled){
        return new Border{Width=30,Height=17,CornerRadius=new CornerRadius(9),
            Background=enabled?Ink:new SolidColorBrush(Color.FromRgb(187,192,199)),
            Padding=new Thickness(2),Child=new System.Windows.Shapes.Ellipse{
                Fill=Brushes.White,Width=13,Height=13,HorizontalAlignment=enabled?HorizontalAlignment.Right:HorizontalAlignment.Left
            }};
    }
    ContextMenu activeMenu;
    ContextMenu BuildMenu(bool fromTray,bool paired,bool enabled){
        var menu=new ContextMenu{Style=(Style)view.Resources["Flyout"],StaysOpen=false};
        Action<string,string,Action> add=(title,icon,run)=>{
            var item=new MenuItem{Header=title,Icon=Mark(icon),Style=(Style)view.Resources["FlyoutItem"]};
            item.Click+=delegate{menu.IsOpen=false;Post(()=>Safe(run));};
            menu.Items.Add(item);
        };
        Action rule=()=>menu.Items.Add(new Separator{Template=(ControlTemplate)view.Resources["FlyoutLine"]});
        if(fromTray){
            add("打开轻传",HomeIcon,BringUp);
            rule();
            add("选择文件发送",PlusIcon,delegate{BringUp();Choose();});
            add("发送剪贴板",ClipIcon,ClipboardSend);
            add("接收文件夹",FolderIcon,OpenFolder);
        }else{
            add("本机 IP 地址",NetworkIcon,Ip);
            add("右键发送",PointerIcon,ToggleMenu);
            var toggle=(MenuItem)menu.Items[1];
            toggle.Tag=Switch(enabled);
            System.Windows.Automation.AutomationProperties.SetName(toggle,enabled?"关闭右键发送":"开启右键发送");
            add("切换或添加设备",HomeIcon,Devices);
            add("更改接收位置",FolderIcon,PickFolder);
            add("开机启动",OffIcon,ToggleStartup);
            ((MenuItem)menu.Items[menu.Items.Count-1]).Tag=Switch(StartupEnabled());
            add("检查更新","M10 2V13 M5 8L10 13L15 8 M3 14V18H17V14",CheckUpdate);
            if(paired)add("解除设备配对",UnlinkIcon,Forget);
        }
        rule();
        add("退出轻传",OffIcon,Quit);
        return menu;
    }
    void ShowMenu(bool fromTray){
        if(dialog!=null){dialog.Activate();return;}
        if(activeMenu!=null)activeMenu.IsOpen=false;
        var menu=BuildMenu(fromTray,server.Device!="",!fromTray&&HasMenu());
        activeMenu=menu;
        if(fromTray)menu.Placement=PlacementMode.MousePoint;
        else{
            menu.PlacementTarget=Btn("More");
            menu.Placement=PlacementMode.Bottom;
            menu.HorizontalOffset=Btn("More").ActualWidth-216;
            menu.VerticalOffset=-6;
        }
        menu.Closed+=delegate{if(activeMenu==menu)activeMenu=null;};
        menu.IsOpen=true;
    }
    const string StartupKey=@"Software\Microsoft\Windows\CurrentVersion\Run";
    static string StartupCommand(){return "\""+Forms.Application.ExecutablePath+"\" --tray";}
    static bool StartupEnabled(){
        using(var key=Microsoft.Win32.Registry.CurrentUser.OpenSubKey(StartupKey))
            return key!=null&&String.Equals(key.GetValue("LiteDrop") as string,StartupCommand(),StringComparison.OrdinalIgnoreCase);
    }
    void ToggleStartup(){
        using(var key=Microsoft.Win32.Registry.CurrentUser.CreateSubKey(StartupKey)){
            if(StartupEnabled())key.DeleteValue("LiteDrop",false);
            else key.SetValue("LiteDrop",StartupCommand());
        }
        ShowStatus(StartupEnabled()?"已开启开机静默启动":"已关闭开机启动",0);
    }
    void PickFolder(){
        using(var picker=new Forms.FolderBrowserDialog{SelectedPath=folder,Description="选择接收文件夹"}){
            if(picker.ShowDialog()!=Forms.DialogResult.OK)return;
            string target=picker.SelectedPath;
            using(var probe=new System.IO.FileStream(System.IO.Path.Combine(target,System.Guid.NewGuid()+".tmp"),
                System.IO.FileMode.CreateNew,System.IO.FileAccess.Write,System.IO.FileShare.None,1,System.IO.FileOptions.DeleteOnClose)){}
            System.IO.File.WriteAllText(System.IO.Path.Combine(config,"receive-folder"),target);
            server.folder=folder=target;
            ShowStatus("接收位置  ·  "+folder,0);
        }
    }
    void Devices(){
        if(activeMenu!=null)activeMenu.IsOpen=false;
        var menu=new ContextMenu{Style=(Style)view.Resources["Flyout"],PlacementTarget=Btn("Badge"),
            Placement=PlacementMode.Bottom,HorizontalOffset=-12};
        Action<string,string,Action> add=(label,icon,run)=>{
            var text=new TextBlock{Text=label,MaxWidth=136,TextTrimming=TextTrimming.CharacterEllipsis};
            var item=new MenuItem{Header=text,ToolTip=label,Icon=Mark(icon),Style=(Style)view.Resources["FlyoutItem"]};
            item.Click+=delegate{menu.IsOpen=false;Post(()=>Safe(run));};
            menu.Items.Add(item);
        };
        foreach(string device in server.Devices()){
            string name=device;
            add(server.Label(name),HomeIcon,delegate{
                server.Select(name);
                ShowStatus("发送到  "+name,0);
            });
        }
        add("添加电脑",PlusIcon,FindComputer);
        add("连接手机或平板",NetworkIcon,delegate{
            Ask("连接手机或平板","打开安卓端轻传，点设备名称或「添加设备」，选择 "+Environment.MachineName+"。核对配对码后，在本机确认。已配对多台设备时，点设备名选择发送目标。",null,null,Ips().Split(new[]{' '},StringSplitOptions.RemoveEmptyEntries));
        });
        activeMenu=menu;
        menu.Closed+=delegate{if(activeMenu==menu)activeMenu=null;};
        menu.IsOpen=true;
    }
    void FindComputer(){
        if(dialog!=null){dialog.Activate();return;}
        var popup=MakeDialog(view,"添加电脑","打开另一台电脑的轻传，选择设备或输入它的 IPv4 地址。","连接",null,null);
        var panel=(StackPanel)((Border)popup.Content).Child;
        var field=new TextBox{Padding=new Thickness(9),Margin=new Thickness(0,12,0,0),FontSize=16,MaxLength=15};
        panel.Children.Insert(panel.Children.Count-1,field);
        string name=null,chosen=null;
        var list=new StackPanel();
        panel.Children.Insert(panel.Children.Count-1,new ScrollViewer{Content=list,MaxHeight=156,VerticalScrollBarVisibility=ScrollBarVisibility.Auto});
        System.Threading.ThreadPool.QueueUserWorkItem(delegate{
            try{
                var hosts=DropServer.Nearby();
                var own=Ips().Split(' ');
                Post(delegate{
                    if(dialog!=popup)return;
                    foreach(var entry in hosts){
                        if(Array.IndexOf(own,entry.Key)>=0)continue;
                        string ip=entry.Key,label=entry.Value;
                        var row=new Button{Content=label+"  ·  "+ip,Style=(Style)view.Resources[typeof(Button)],Height=38};
                        row.Click+=delegate{name=label;chosen=ip;field.Text=ip;popup.DialogResult=true;};
                        list.Children.Add(row);
                    }
                });
            }catch(System.Net.Sockets.SocketException){Post(()=>ShowStatus("查找失败，可输入 IP",0));}
        });
        popup.Owner=this;popup.WindowStartupLocation=WindowStartupLocation.CenterOwner;
        dialog=popup;
        try{if(popup.ShowDialog()!=true)return;}finally{dialog=null;}
        string host=field.Text.Trim();
        System.Net.IPAddress address;
        if(!System.Net.IPAddress.TryParse(host,out address)||host.Split('.').Length!=4||
            address.AddressFamily!=System.Net.Sockets.AddressFamily.InterNetwork)throw new Exception("请填写正确的 IPv4 地址");
        ShowStatus("正在连接  "+host,0);
        System.Threading.ThreadPool.QueueUserWorkItem(delegate{
            try{
                server.PairComputer(host,chosen==host?name:host,code=>Post(()=>ShowStatus("配对码  "+code+"  ·  请在对方电脑确认",0)));
                Post(()=>ShowStatus("电脑已配对，点击设备名选择发送目标",100));
            }catch(Exception){Post(()=>ShowStatus("配对失败，请核对地址和两端版本",0));}
        });
    }
    bool checkingUpdate;
    static Version LatestVersion(){
        try{return ApiVersion();}
        catch(System.Net.WebException error){
            using(var response=error.Response as System.Net.HttpWebResponse){
                if(response==null||((int)response.StatusCode!=403&&(int)response.StatusCode!=429))throw;
            }
            var request=(System.Net.HttpWebRequest)System.Net.WebRequest.Create(ReleasePage);
            request.AllowAutoRedirect=false;
            request.Timeout=10000;
            request.UserAgent="LiteDrop";
            using(var redirect=request.GetResponse()){
                var location=new Uri(request.RequestUri,redirect.Headers["Location"]);
                return ParseRelease(location.Segments[location.Segments.Length-1]);
            }
        }
    }
    const string ReleasePage="https://github.com/zzwang796-ctrl/LiteDrop/releases/latest";
    static Version ParseRelease(string tag){
        if(tag.StartsWith("v"))tag=tag.Substring(1);
        var version=Version.Parse(tag);
        if(version.Build<0||version.Revision>=0)throw new FormatException();
        return version;
    }
    static Version ApiVersion(){
        var request=(System.Net.HttpWebRequest)System.Net.WebRequest.Create(
            "https://api.github.com/repos/zzwang796-ctrl/LiteDrop/releases/latest");
        request.UserAgent="LiteDrop";
        request.Timeout=request.ReadWriteTimeout=10000;
        request.AllowAutoRedirect=false;
        using(var response=request.GetResponse())
        using(var reader=new System.IO.StreamReader(response.GetResponseStream())){
            var json=new System.Web.Script.Serialization.JavaScriptSerializer();
            var release=json.Deserialize<System.Collections.Generic.Dictionary<string,object>>(reader.ReadToEnd());
            return ParseRelease((string)release["tag_name"]);
        }
    }
    void CheckUpdate(){
        if(checkingUpdate)return;
        checkingUpdate=true;
        if(El<Border>("Track").Visibility!=Visibility.Visible)ShowStatus("正在检查更新…",0);
        System.Threading.ThreadPool.QueueUserWorkItem(delegate{
            Version latest=null;
            try{latest=LatestVersion();}catch(Exception){}
            Post(()=>Safe(()=>{
                checkingUpdate=false;
                if(El<Border>("Track").Visibility==Visibility.Visible)return;
                if(latest==null){
                    ShowStatus("检查失败，请稍后重试",0);
                    return;
                }
                var file=System.Diagnostics.FileVersionInfo.GetVersionInfo(typeof(LiteDrop).Assembly.Location);
                var current=new Version(file.FileMajorPart,file.FileMinorPart,file.FileBuildPart);
                if(latest<=current){
                    ShowStatus("已是最新版本 v"+current,0);
                    return;
                }
                ShowStatus("发现新版 v"+latest,0);
                if(IsVisible&&Ask("发现新版 v"+latest,"当前版本 v"+current+"，是否前往 GitHub 查看更新？","查看新版"))
                    System.Diagnostics.Process.Start(ReleasePage);
            }));
        });
    }
    void More(){ShowMenu(false);}
    Window dialog;
    static Button DialogButton(Grid host,string text,bool primary){
        var b=new Button{Style=(Style)host.Resources["DialogButton"],Content=text,Margin=new Thickness(8,0,0,0)};
        if(primary){b.Background=Ink;b.Foreground=Brushes.White;}
        return b;
    }
    static Window MakeDialog(Grid host,string title,string body,string accept,string code,string[] addresses){
        var panel=new StackPanel{Width=314};
        var frame=new Border{CornerRadius=new CornerRadius(17),Padding=new Thickness(22,16,22,21),Background=Brushes.White,
            BorderThickness=new Thickness(1),BorderBrush=LineColor,Child=panel,Margin=new Thickness(18,14,18,22),
            Effect=new System.Windows.Media.Effects.DropShadowEffect{Color=Color.FromRgb(24,35,48),ShadowDepth=4,BlurRadius=20,Opacity=.18,Direction=270}};
        var popup=new Window{WindowStyle=WindowStyle.None,ResizeMode=ResizeMode.NoResize,AllowsTransparency=true,
            Background=Brushes.Transparent,ShowInTaskbar=false,SizeToContent=SizeToContent.WidthAndHeight,
            WindowStartupLocation=WindowStartupLocation.CenterScreen,FontFamily=new FontFamily("Segoe UI, Microsoft YaHei UI"),
            Foreground=Ink,FontSize=14,Title=title,Content=frame,UseLayoutRounding=true};
        TextOptions.SetTextFormattingMode(popup,TextFormattingMode.Display);
        var header=new DockPanel{Background=Brushes.Transparent};
        var close=new Button{Content=Mark(CrossIcon),Width=30,Height=30,Style=(Style)host.Resources[typeof(Button)]};
        System.Windows.Automation.AutomationProperties.SetName(close,"关闭");
        close.Click+=delegate{popup.Close();};
        DockPanel.SetDock(close,Dock.Right);header.Children.Add(close);
        header.Children.Add(new TextBlock{Text=title,FontSize=18,FontWeight=FontWeights.Bold,VerticalAlignment=VerticalAlignment.Center});
        header.MouseLeftButtonDown+=delegate{if(Mouse.LeftButton==MouseButtonState.Pressed)popup.DragMove();};
        panel.Children.Add(header);
        panel.Children.Add(new TextBlock{Text=body,TextWrapping=TextWrapping.Wrap,LineHeight=22,Foreground=Secondary,Margin=new Thickness(0,11,0,0)});
        if(code!=null){
            var value=new TextBlock{Text=code,FontFamily=new FontFamily("Consolas"),FontWeight=FontWeights.Bold,FontSize=30,HorizontalAlignment=HorizontalAlignment.Center};
            panel.Children.Add(new Border{Background=Paper,CornerRadius=new CornerRadius(11),Padding=new Thickness(0,13,0,13),Child=value,Margin=new Thickness(0,14,0,0)});
        }
        if(addresses!=null){
            var list=new StackPanel();
            foreach(string address in addresses){
                var row=new DockPanel{Margin=new Thickness(0,4,0,4)};
                var copy=new Button{Content="复制",Style=(Style)host.Resources[typeof(Button)],FontSize=13,Width=70};
                copy.Click+=delegate{
                    try{Clipboard.SetText(address);copy.Content="已复制";}
                    catch(System.Runtime.InteropServices.COMException){copy.Content="请重试";}
                };
                DockPanel.SetDock(copy,Dock.Right);row.Children.Add(copy);
                row.Children.Add(new TextBlock{Text=address,VerticalAlignment=VerticalAlignment.Center,FontFamily=new FontFamily("Consolas"),FontSize=16});
                list.Children.Add(row);
            }
            if(addresses.Length==0)list.Children.Add(new TextBlock{Text="当前没有可用的 IPv4 地址",Margin=new Thickness(0,8,0,8)});
            var scroll=new ScrollViewer{MaxHeight=148,VerticalScrollBarVisibility=ScrollBarVisibility.Auto,Content=list};
            panel.Children.Add(new Border{Background=Paper,CornerRadius=new CornerRadius(11),Padding=new Thickness(13,3,6,3),Margin=new Thickness(0,13,0,0),Child=scroll});
        }
        var footer=new StackPanel{Orientation=Orientation.Horizontal,HorizontalAlignment=HorizontalAlignment.Right,Margin=new Thickness(0,20,0,0)};
        var cancel=DialogButton(host,accept==null?"完成":"取消",accept==null);
        cancel.IsCancel=true;
        cancel.Click+=delegate{popup.DialogResult=false;};footer.Children.Add(cancel);
        if(accept!=null){
            var confirm=DialogButton(host,accept,true);
            confirm.Click+=delegate{popup.DialogResult=true;};footer.Children.Add(confirm);
        }
        panel.Children.Add(footer);
        popup.Loaded+=delegate{cancel.Focus();};
        return popup;
    }
    bool Ask(string title,string body,string accept=null,string code=null,string[] addresses=null){
        if(dialog!=null){dialog.Activate();return false;}
        if(activeMenu!=null)activeMenu.IsOpen=false;
        dialog=MakeDialog(view,title,body,accept,code,addresses);
        dialog.Owner=this;dialog.WindowStartupLocation=WindowStartupLocation.CenterOwner;
        try{return dialog.ShowDialog()==true;}finally{dialog=null;}
    }
    void Ip(){
        Ask("本机 IP 地址",Environment.MachineName+"   ·   选择与安卓设备同网段的地址。",null,null,Ips().Split(new[]{' '},StringSplitOptions.RemoveEmptyEntries));
    }
    static void Notice(string title,string message){
        try{
            using(var s=typeof(LiteDrop).Assembly.GetManifestResourceStream("Glass.xaml")){
                var host=(Grid)System.Windows.Markup.XamlReader.Load(s);
                MakeDialog(host,title,message,null,null,null).ShowDialog();
            }
        }catch(Exception){MessageBox.Show(message,title);}
    }
}
