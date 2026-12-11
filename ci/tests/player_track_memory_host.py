#!/usr/bin/env python3
"""Compile production AudioTracks/Subtitles/AudioPrefs/SubtitlePrefs against local stubs."""
from pathlib import Path
import argparse, os, subprocess, tempfile

ROOT = Path(__file__).resolve().parents[2]

STUBS = {
"org/json/JSONArray.java": '''package org.json;
import java.util.ArrayList; import java.util.List;
public class JSONArray {
 private final List<Object> items=new ArrayList<>();
 public JSONArray add(Object value){items.add(value);return this;}
 public int length(){return items.size();}
 public JSONObject optJSONObject(int i){Object v=i>=0&&i<items.size()?items.get(i):null;return v instanceof JSONObject?(JSONObject)v:null;}
}''',
"org/json/JSONObject.java": '''package org.json;
import java.util.HashMap; import java.util.Map;
public class JSONObject {
 private final Map<String,Object> values=new HashMap<>();
 public JSONObject put(String key,Object value){values.put(key,value);return this;}
 public JSONObject put(String key,int value){values.put(key,Integer.valueOf(value));return this;}
 public JSONObject put(String key,boolean value){values.put(key,Boolean.valueOf(value));return this;}
 public JSONArray optJSONArray(String key){Object v=values.get(key);return v instanceof JSONArray?(JSONArray)v:null;}
 public JSONObject optJSONObject(String key){Object v=values.get(key);return v instanceof JSONObject?(JSONObject)v:null;}
 public String optString(String key){Object v=values.get(key);return v==null?"":String.valueOf(v);}
 public String optString(String key,String fallback){Object v=values.get(key);return v==null?fallback:String.valueOf(v);}
 public int optInt(String key,int fallback){Object v=values.get(key);return v instanceof Number?((Number)v).intValue():fallback;}
 public boolean optBoolean(String key,boolean fallback){Object v=values.get(key);return v instanceof Boolean?((Boolean)v).booleanValue():fallback;}
}''',
"android/content/SharedPreferences.java": '''package android.content;
import java.util.Map;
public interface SharedPreferences {
 Map<String,?> getAll();
 String getString(String key,String fallback);
 boolean getBoolean(String key,boolean fallback);
 int getInt(String key,int fallback);
 boolean contains(String key);
 Editor edit();
 interface Editor {
  Editor putString(String key,String value);
  Editor putBoolean(String key,boolean value);
  Editor putInt(String key,int value);
  Editor remove(String key);
  void apply();
  boolean commit();
 }
}''',
"android/content/Context.java": '''package android.content;
import java.util.HashMap; import java.util.Map;
public class Context {
 public static final int MODE_PRIVATE=0;
 private final Map<String,MemoryPrefs> stores=new HashMap<>();
 public SharedPreferences getSharedPreferences(String name,int mode){
  MemoryPrefs p=stores.get(name); if(p==null){p=new MemoryPrefs();stores.put(name,p);} return p;
 }
 public static final class MemoryPrefs implements SharedPreferences {
  private final Map<String,Object> values=new HashMap<>();
  public Map<String,?> getAll(){return new HashMap<String,Object>(values);}
  public String getString(String key,String fallback){Object v=values.get(key);return v==null?fallback:String.valueOf(v);}
  public boolean getBoolean(String key,boolean fallback){Object v=values.get(key);return v instanceof Boolean?((Boolean)v).booleanValue():fallback;}
  public int getInt(String key,int fallback){Object v=values.get(key);return v instanceof Number?((Number)v).intValue():fallback;}
  public boolean contains(String key){return values.containsKey(key);}
  public Editor edit(){return new Editor(){ public Editor putString(String k,String v){values.put(k,v);return this;} public Editor putBoolean(String k,boolean v){values.put(k,Boolean.valueOf(v));return this;} public Editor putInt(String k,int v){values.put(k,Integer.valueOf(v));return this;} public Editor remove(String k){values.remove(k);return this;} public void apply(){} public boolean commit(){return true;} };}
 }
}''',
"com/yamada/embypocket/AudioCaps.java": '''package com.yamada.embypocket;
public final class AudioCaps {
 public static boolean ffmpegExtension(){return false;}
 public static boolean hasDecoder(String mime){return false;}
}''',
}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jdk", required=True)
    args = parser.parse_args()
    suffix = ".exe" if os.name == "nt" else ""
    bin_dir = Path(args.jdk) / "bin"
    with tempfile.TemporaryDirectory(prefix="player-track-memory-") as temp:
        run = Path(temp)
        sources = []
        for rel, text in STUBS.items():
            path = run / rel
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8")
            sources.append(path)
        for name in ("AudioTracks.java", "Subtitles.java", "AudioPrefs.java", "SubtitlePrefs.java"):
            path = run / "com/yamada/embypocket" / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text((ROOT / "src/com/yamada/embypocket" / name).read_text(encoding="utf-8"), encoding="utf-8")
            sources.append(path)
        contract = run / "com/yamada/embypocket/PlayerTrackMemoryContract.java"
        contract.write_text((ROOT / "ci/tests/PlayerTrackMemoryContract.java").read_text(encoding="utf-8"), encoding="utf-8")
        sources.append(contract)
        subprocess.run([str(bin_dir / ("javac" + suffix)), "--release", "8", "-encoding", "UTF-8", "-d", temp, *map(str, sources)], check=True)
        subprocess.run([str(bin_dir / ("java" + suffix)), "-cp", temp, "com.yamada.embypocket.PlayerTrackMemoryContract"], check=True)

if __name__ == "__main__":
    main()
