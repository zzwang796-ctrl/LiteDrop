using System;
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
