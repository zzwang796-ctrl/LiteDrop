// Windows 直传测试 · 验证旧配对迁移和两台电脑双向收发
using System;
using System.IO;
using System.Net;
using System.Threading;
class DesktopTest {
    static DropServer Create(string root,string address){
        var s=new DropServer(root,root);
        s.Report=(msg,v)=>Console.WriteLine(msg);
        s.Refresh=delegate{};
        s.Received=delegate{};
        s.StartOn(IPAddress.Parse(address));
        return s;
    }
    static void Main(){
        string dir=Path.GetFullPath("desktop-"+Guid.NewGuid());
        string old=Directory.CreateDirectory(Path.Combine(dir,"legacy")).FullName;
        var sample=System.Text.Encoding.UTF8.GetBytes(new string('a',64)+"Xiaomi Pad 8");
        File.WriteAllBytes(Path.Combine(old,"peer"),System.Security.Cryptography.ProtectedData.Protect(sample,null,System.Security.Cryptography.DataProtectionScope.CurrentUser));
        var migrated=new DropServer(old,old);
        if(migrated.Device!="Xiaomi Pad 8")throw new Exception("old pairing not loaded");
        migrated.Refresh=delegate{};
        migrated.Select(migrated.Device);
        if(new DropServer(old,old).Device!="Xiaomi Pad 8")throw new Exception("legacy migration");
        migrated.Forget();
        if(new DropServer(old,old).Device!="")throw new Exception("legacy pairing restored after revocation");
        Console.WriteLine("PASS Windows legacy pairing migration");
        string left=Path.Combine(dir,"left"),right=Path.Combine(dir,"right");
        var a=Create(left,"127.0.0.2");
        var b=Create(right,"127.0.0.3");
        string sent=null,received=null;
        b.Approve=(name,code)=>{received=code;return true;};
        a.PairComputer("127.0.0.3","second",code=>sent=code);
        if(sent!=received||sent==null)throw new Exception("Pairing codes");
        File.WriteAllText(Path.Combine(left,"one.txt"),"照片");
        File.WriteAllText(Path.Combine(right,"two.txt"),"链接");
        a.Add(Path.Combine(left,"one.txt"));
        b.Add(Path.Combine(right,"two.txt"));
        for(int i=0;i<150&&(!File.Exists(Path.Combine(left,"two.txt"))||!File.Exists(Path.Combine(right,"one.txt")));i++)Thread.Sleep(100);
        if(File.ReadAllText(Path.Combine(left,"two.txt"))!="链接"||File.ReadAllText(Path.Combine(right,"one.txt"))!="照片")throw new Exception();
        Console.WriteLine("PASS PC to PC both directions");
    }
}
