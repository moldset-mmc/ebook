"""Build and sign the EVECTUM E-Book APK. Run from any directory with Android SDK, NDK and Rust."""
from pathlib import Path
import argparse
import hashlib
import os
import platform
import shutil
import subprocess
import urllib.request
import zipfile
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ABIS = {"arm64-v8a": ("aarch64-linux-android", "aarch64-linux-android"), "x86_64": ("x86_64-linux-android", "x86_64-linux-android")}
def run(*cmd, env=None):
    subprocess.run(list(map(str, cmd)), check=True, env=env)

def make_vectors(folder):
    namespace = "http://schemas.android.com/apk/res/android"
    ET.register_namespace("android",namespace)
    def attributes(**values):
        return {"{"+namespace+"}"+k:v for k,v in values.items()}
    for theme in ["Light","Dark"]:
        for variant in ["Master","Signature"]:
            svg = ET.parse(ROOT/"assets/brand"/f"EVECTUM_Original_{variant}_On_{theme}_Transparent.svg")
            root = ET.Element("vector",attributes(width="180dp",height="42dp",viewportWidth="1445",viewportHeight="335"))
            for path in svg.getroot().iter("{http://www.w3.org/2000/svg}path"):
                parent = root
                if path.get("transform"):
                    nums=re.fullmatch(r"translate\(([-.\d]+) ([-.\d]+)\) scale\(([-.\d]+) ([-.\d]+)\)",path.get("transform"))
                    if not nums: raise ValueError("Unsupported brand transform")
                    x,y,sx,sy=nums.groups()
                    parent=ET.SubElement(root,"group",attributes(translateX=x,translateY=y,scaleX=sx,scaleY=sy))
                ET.SubElement(parent,"path",attributes(pathData=path.attrib["d"],fillColor=path.attrib["fill"],fillType="evenOdd" if path.get("fill-rule")=="evenodd" else "nonZero"))
            ET.ElementTree(root).write(folder/(variant.lower()+"_"+theme.lower()+".xml"),encoding="utf-8",xml_declaration=True)

def layout_parser(build):
    path=build/"jsoup.jar"
    if not path.exists():
        urllib.request.urlretrieve("https://repo.maven.apache.org/maven2/org/jsoup/jsoup/1.18.3/jsoup-1.18.3.jar",path)
    if hashlib.sha256(path.read_bytes()).hexdigest()!="5be1ccd3228ae5fd6eed1bd6d827bac2bc65b91c20e9957d16ea65f739f15302":
        raise RuntimeError("Layout parser checksum mismatch")
    return path

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--build",type=Path,default=ROOT/"build")
    parser.add_argument("--out",type=Path,default=ROOT/"dist")
    parser.add_argument("--preview", action="store_true", help="Build a side-by-side test installation")
    args=parser.parse_args()
    build=args.build.resolve()
    build.mkdir(parents=True,exist_ok=True)
    sdk=Path(os.environ.get("ANDROID_HOME",os.environ.get("ANDROID_SDK_ROOT",".")))
    jar=Path(os.environ.get("ANDROID_JAR",sdk/"platforms/android-35/android.jar")).resolve()
    bt=Path(os.environ.get("ANDROID_BUILD_TOOLS",sdk/"build-tools/35.0.0")).resolve()
    ndk=Path(os.environ["ANDROID_NDK_HOME"]).resolve()
    host="darwin-x86_64" if platform.system()=="Darwin" else "linux-x86_64"
    llvm=ndk/"toolchains/llvm/prebuilt"/host/"bin"
    target=Path(os.environ.get("CARGO_TARGET_DIR",build/"rust")).resolve()
    libs={}
    for abi,(triple,cc) in ABIS.items():
        env=os.environ.copy()
        env["CARGO_TARGET_DIR"]=str(target)
        env["CARGO_TARGET_"+triple.upper().replace("-","_")+"_LINKER"]=str(llvm/(cc+"30-clang"))
        run("cargo","build","--manifest-path",ROOT/"Cargo.toml","--release","--locked","--lib","--target",triple,env=env)
        name = "libebook.so"
        dest = build/"staged"/abi/name
        dest.parent.mkdir(parents=True,exist_ok=True)
        shutil.copyfile(target/triple/"release"/name,dest)
        run(llvm/"llvm-strip","--strip-unneeded",dest)
        libs["lib/"+abi+"/"+name]=dest
    obj=build/"android"
    if obj.exists():shutil.rmtree(obj)
    for name in ["assets","generated","classes","dex"]:(obj/name).mkdir(parents=True,exist_ok=True)
    for theme in ["Light","Dark"]:
        shutil.copyfile(ROOT/"assets/brand"/f"EVECTUM_Original_Master_On_{theme}_Transparent.svg",obj/"assets"/(theme.lower()+".svg"))
    shutil.copyfile(ROOT/"assets/script.ttf",obj/"assets/script.ttf")
    shutil.copytree(ROOT/"licenses",obj/"assets/licenses")
    shutil.copytree(ROOT/"android/res",obj/"res")
    make_vectors(obj/"res/drawable")
    parser_jar=layout_parser(build)
    run(bt/"aapt2","compile","--dir",obj/"res","-o",obj/"resources.zip")
    manifest = ROOT/"android/AndroidManifest.xml"
    package_args = []
    if args.preview:
        doc = ET.parse(manifest)
        app = doc.getroot().find("application")
        android = "{http://schemas.android.com/apk/res/android}"
        app.set(android+"label", "E-Book Preview")
        for element in app:
            name = element.get(android+"name", "")
            if name.startswith("."):
                element.set(android+"name", "online.evectum.ebook"+name)
        manifest = obj/"preview-manifest.xml"
        doc.write(manifest, encoding="utf-8", xml_declaration=True)
        package_args = ["--rename-manifest-package","online.evectum.ebook.preview"]
    run(bt/"aapt2","link",*package_args,"-I",jar,"--manifest",manifest,"--java",obj/"generated","-A",obj/"assets","-o",obj/"base.apk",obj/"resources.zip")
    sources=sorted((ROOT/"android/java").rglob("*.java"))+sorted((obj/"generated").rglob("*.java"))
    if os.getenv("ECJ_JAR"):
        run("java","-jar",os.environ["ECJ_JAR"],"-1.8","-proc:none","-encoding","UTF-8","-classpath",os.pathsep.join(map(str,[jar,parser_jar])),"-d",obj/"classes",*sources)
    else:
        run("javac","--release","8","-encoding","UTF-8","-cp",os.pathsep.join(map(str,[jar,parser_jar])),"-d",obj/"classes",*sources)
    with zipfile.ZipFile(obj/"classes.jar","w") as z:
        for p in (obj/"classes").rglob("*.class"):z.write(p,p.relative_to(obj/"classes"))
    run(bt/"d8","--release","--min-api","30","--lib",jar,"--output",obj/"dex",obj/"classes.jar",parser_jar)
    with zipfile.ZipFile(obj/"base.apk","a",zipfile.ZIP_DEFLATED) as z:
        z.write(obj/"dex/classes.dex","classes.dex")
        for name,path in libs.items():z.write(path,name)
    run(bt/"zipalign","-f","4",obj/"base.apk",obj/"aligned.apk")
    out=args.out.resolve()
    out.mkdir(parents=True,exist_ok=True)
    apk=out/("E-Book-0.1.0-preview3.apk" if args.preview else "E-Book-0.1.0.apk")
    run(bt/"apksigner","sign","--ks",os.environ["APK_KEYSTORE"],"--ks-key-alias",os.environ["APK_KEY_ALIAS"],"--ks-pass","env:APK_STORE_PASS","--v4-signing-enabled","false","--out",apk,obj/"aligned.apk")
    run(bt/"apksigner","verify","--verbose",apk)
    print(hashlib.sha256(apk.read_bytes()).hexdigest(),apk.name)
if __name__=="__main__":main()
