// 跨端测试服务端 · 提供设备切换和重新加载配对记录的测试指令
using System;
using System.IO;
class Test {
 static void Main(){
 string root=Path.Combine(Environment.CurrentDirectory,"test-"+Guid.NewGuid());
 var s=new DropServer(root,root);
 s.Approve=(name,code)=>{Console.WriteLine(code);return true;};
 bool speed=false;
 s.Report=(message,v)=>{if(message.Contains("MB/s"))speed=true;};
 s.Received=name=>{};
 s.Refresh=()=>{};
 s.Start(true);
 Console.WriteLine("READY");
 while(true){
 string cmd=Console.ReadLine();if(cmd==null||cmd=="stop")break;
 if(cmd=="echo")s.Add(Path.Combine(root,"测试 图.png"));
 if(cmd=="shot"){
     var shot=Path.Combine(root,"shot.png");File.Copy(Path.Combine(root,"测试 图.png"),shot);
     s.Add(shot,true);
 }
 if(cmd=="pending")Console.WriteLine(s.Pending+":"+File.Exists(Path.Combine(root,"shot.png")));
 if(cmd=="validate"){
     var loaded=new DropServer(root,root);
     bool ok=File.Exists(Path.Combine(root,"测试 图 (2).png"))&&!File.Exists(Path.Combine(root,"partial.jpg"))&&Directory.GetFiles(root,"*.part").Length==0&&loaded.Device=="Android";
     Console.WriteLine(ok?"VALID":"ERROR");
 }
 if(cmd=="retry"){s.Retry();Console.WriteLine("OK");}
 if(cmd=="count")Console.WriteLine(Directory.GetFiles(root,"batch*.png").Length+":"+speed);
 if(cmd=="selectFirst"){s.Select("Android");Console.WriteLine("OK");}
 if(cmd=="devices"){
     var reloaded=new DropServer(root,root);
     Console.WriteLine(reloaded.Devices().Length+":"+reloaded.Device);
 }
 if(cmd=="selectPad"){s.Select("Pad");Console.WriteLine("OK");}
 if(cmd=="forget"){s.Forget();Console.WriteLine("DONE");}
 }
 }
}
