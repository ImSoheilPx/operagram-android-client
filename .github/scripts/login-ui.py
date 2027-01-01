import re, subprocess, time, xml.etree.ElementTree as ET
from pathlib import Path
def adb(*args):
    return subprocess.check_output(["adb",*map(str,args)])
def shell(*args):
    return adb("shell",*args)
def snap(name):
    time.sleep(1.2)
    Path("screens/"+name+".png").write_bytes(adb("exec-out","screencap","-p"))
    shell("uiautomator","dump","/sdcard/login.xml")
    xml=shell("cat","/sdcard/login.xml")
    root=ET.fromstring(xml)
    print(name, [n.get("text") for n in root.iter("node") if n.get("text") and n.get("password")!="true"][:22])
    return list(root.iter("node"))
def tap(n):
    x,y,r,b=map(int,re.findall(r'\d+',n.get("bounds")))
    shell("input","tap",(x+r)//2,(y+b)//2)
def match(nodes,pattern):
    return next(n for n in nodes if re.search(pattern,n.get('text','')+' '+n.get('content-desc',''),re.I))
Path("screens").mkdir(exist_ok=True)
shell('wm','size','1080x2160')
shell('wm','density','420')
shell("settings","put","secure","show_ime_with_hard_keyboard","1")
shell("svc","wifi","disable")
shell("svc","data","disable")
shell("monkey","-p","com.operagram.messenger","-c","android.intent.category.LAUNCHER","1")
time.sleep(17)
nodes=snap("login")
for _ in range(4):
    if any(n.get('password')=='true' for n in nodes):break
    button=next((n for n in nodes if re.search("don't allow|not now|cancel|continue",n.get("text",""),re.I)),None)
    if button is not None:tap(button)
    nodes=snap("login")
def field(nodes,pw):
    return next(n for n in nodes if "EditText" in n.get("class","") and n.get("password")==pw)
tap(field(nodes,"false"))
time.sleep(2)
nodes=snap("login")
shell("input","text","OperaDemo")
nodes=snap("name")
tap(field(nodes,"true"))
nodes=snap("focused")
assert field(nodes,"true").get("focused")=="true"
shell("input","text","DemoOnly123")
nodes=snap("filled")
assert field(nodes,"false").get('text')=="OperaDemo"
if b'mInputShown=true' in shell("dumpsys","input_method"):shell("input","keyevent",4)
nodes=snap("credentials")
tap(match(nodes,"create account"))
nodes=snap("invitation")
if b'mInputShown=true' in shell("dumpsys","input_method"):shell("input","keyevent",4)
nodes=snap("register")
match(nodes,"invitation code")
tap(match(nodes,"edit credentials"))
nodes=snap("returned")
assert field(nodes,"false").get('text')=="OperaDemo" and field(nodes,"true").get('password')=='true'
