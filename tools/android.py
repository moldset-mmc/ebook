"""Build and sign the EVECTUM E-Book APK. Run from any directory with Android SDK, NDK and Rust."""
from pathlib import Path
import argparse
import hashlib
import os
import platform
import shutil
import subprocess
import tarfile
import urllib.request
import zipfile
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ABIS = {"arm64-v8a": ("aarch64-linux-android", "aarch64-linux-android"), "x86_64": ("x86_64-linux-android", "x86_64-linux-android")}
WHISPER_VERSION = "1.9.6"
WHISPER_SHA = "7ab15dc88022d2425ad94dcffd8abbf1b6d7018089b4e48d6b40780738e0b445"

def run(*cmd, env=None):
    subprocess.run(list(map(str, cmd)), check=True, env=env)

def whisper_source(build):
    if os.getenv("WHISPER_SOURCE"):
        return Path(os.environ["WHISPER_SOURCE"]).resolve()
    source = build / ("whisper.cpp-" + WHISPER_VERSION)
    if not source.exists():
        archive = build / "whisper.tar.gz"
        urllib.request.urlretrieve("https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/refs/tags/v" + WHISPER_VERSION, archive)
        if hashlib.sha256(archive.read_bytes()).hexdigest() != WHISPER_SHA:
            raise RuntimeError("whisper.cpp checksum mismatch")
        with tarfile.open(archive) as t:
            t.extractall(build, filter="data")
    return source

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
    args=parser.parse_args()
    build=args.build.resolve()
    build.mkdir(parents=True,exist_ok=True)
    sdk=Path(os.environ.get("ANDROID_HOME",os.environ.get("ANDROID_SDK_ROOT",".")))
    jar=Path(os.environ.get("ANDROID_JAR",sdk/"platforms/android-35/android.jar")).resolve()
    bt=Path(os.environ.get("ANDROID_BUILD_TOOLS",sdk/"build-tools/35.0.0")).resolve()
    ndk=Path(os.environ["ANDROID_NDK_HOME"]).resolve()
    host="darwin-x86_64" if platform.system()=="Darwin" else "linux-x86_64"
    llvm=ndk/"toolchains/llvm/prebuilt"/host/"bin"
    source=whisper_source(build)
    target=Path(os.environ.get("CARGO_TARGET_DIR",build/"rust")).resolve()
    libs={}
    for abi,(triple,cc) in ABIS.items():
        env=os.environ.copy()
        env["CARGO_TARGET_DIR"]=str(target)
        env["CARGO_TARGET_"+triple.upper().replace("-","_")+"_LINKER"]=str(llvm/(cc+"30-clang"))
        run("cargo","build","--manifest-path",ROOT/"Cargo.toml","--release","--locked","--lib","--target",triple,env=env)
        voice=build/"voice"/abi
        run("cmake","-S",ROOT/"voice","-B",voice,"-G","Ninja","-DCMAKE_BUILD_TYPE=Release","-DWHISPER_SOURCE="+str(source),"-DCMAKE_TOOLCHAIN_FILE="+str(ndk/"build/cmake/android.toolchain.cmake"),"-DANDROID_ABI="+abi,"-DANDROID_PLATFORM=android-30","-DANDROID_STL=c++_static","-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
        run("cmake","--build",voice,"--target","ebook_voice","-j",os.getenv("JOBS","4"))
        for name,path in [("libebook.so",target/triple/"release/libebook.so"),("libebook_voice.so",voice/"libebook_voice.so")]:
            dest=build/"staged"/abi/name
            dest.parent.mkdir(parents=True,exist_ok=True)
            shutil.copyfile(path,dest)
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
    run(bt/"aapt2","link","-I",jar,"--manifest",ROOT/"android/AndroidManifest.xml","--java",obj/"generated","-A",obj/"assets","-o",obj/"base.apk",obj/"resources.zip")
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
    apk=out/"E-Book-0.1.0.apk"
    run(bt/"apksigner","sign","--ks",os.environ["APK_KEYSTORE"],"--ks-key-alias",os.environ["APK_KEY_ALIAS"],"--ks-pass","env:APK_STORE_PASS","--v4-signing-enabled","false","--out",apk,obj/"aligned.apk")
    run(bt/"apksigner","verify","--verbose",apk)
    print(hashlib.sha256(apk.read_bytes()).hexdigest(),apk.name)
if __name__=="__main__":main()
