"""Run from any directory with a JDK 17+ and Python 3. Optional ffmpeg decodes the media fixtures."""
import os
import pathlib
import re
import shutil
import sqlite3
import subprocess
import tempfile
import xml.etree.ElementTree as ET

root = pathlib.Path(__file__).resolve().parents[1]
os.chdir(root)
base = pathlib.Path("app/src/main/java/com/mizan/launcher")
with tempfile.TemporaryDirectory() as build:
    compiler = ["javac"] if shutil.which("javac") else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
    subprocess.run(compiler + ["-source","17","-target","17","-Xlint:-options","-d",build,str(base/"core/SettingsDpad.java"),
                                str(base/"core/PlaylistMedia.java"),"verification/HostChecks.java"], check=True)
    subprocess.run(["java","-cp",build,"HostChecks"], check=True)

with sqlite3.connect(":memory:") as db:
    for file in ["CatalogDatabase.kt","ProfileMediaStore.kt"]:
        for sql in re.findall(r'db\.execSQL\("(CREATE [^"]+)"\)',(base/"data"/file).read_text()):
            db.execute(sql)
    row = ("live","m3u",42,"m3u:live:News","news","42|News")
    db.execute("INSERT INTO media(kind,source,sid,category,name,payload) VALUES(?,?,?,?,?,?)",row)
    db.execute("INSERT INTO state VALUES(1,?)",("legacy-index",))
    db.execute("INSERT INTO episode VALUES(15,'99',2,3,'The Pier','sample.mp4')")
    db.execute("INSERT INTO profile_media VALUES(1,'iptv_resume','position')")
    db.commit()
    try:
        with db:
            db.execute("DELETE FROM media")
            db.execute("DELETE FROM episode")
            db.execute("UPDATE state SET catalog='partial'")
            raise ValueError("interrupted refresh")
    except ValueError:
        pass
    assert db.execute("SELECT payload FROM media WHERE kind=? AND source=? AND sid=?",row[:3]).fetchone() == ("42|News",)
    assert db.execute("SELECT number FROM episode ORDER BY season,number").fetchone() == (3,)
    assert db.execute("SELECT catalog FROM state").fetchone() == ("legacy-index",)
    assert not db.execute("SELECT payload FROM profile_media WHERE profile=2").fetchall()
    assert not db.execute("SELECT payload FROM media WHERE category NOT IN (?)",(row[3],)).fetchall()
    profile_source = (base/"data/ProfileMediaStore.kt").read_text()
    def actual_sql(prefix):
        return next(statement for statement in re.findall(r'"((?:SELECT|INSERT)[^"]+)"',profile_source)
                    if statement.startswith(prefix))
    played = actual_sql("INSERT OR IGNORE INTO plays")
    chart = actual_sql("SELECT sid,source,count(*)")
    samples = [(1,"A","once","vod","xtream","10","A1",100),
               (1,"A","once","vod","xtream","10","A1",100),
               (1,"A","twice","vod","xtream","10","A1",110),
               (1,"A","other","vod","xtream","11","A1",120),
               (1,"A","expired","vod","xtream","12","A1",12),
               (1,"B","new-feed","vod","xtream","10","A1",125),
               (2,"A","new-profile","vod","xtream","10","A1",125),
               (1,"A","show","series","xtream","10","B1",125)]
    db.executemany(played,samples)
    assert list(db.execute(chart,(1,"A","vod",70))) == [("10","xtream",2,"A1"),("11","xtream",1,"A1")]
    assert list(db.execute(chart,(1,"A","series",70))) == [("10","xtream",1,"B1")]
    advance = actual_sql("INSERT OR REPLACE INTO following")
    db.executemany(advance,[(1,"A",10,"2","Drama",100),(1,"A",10,"3","Drama",120),(2,"A",10,"4","Drama",120)])
    assert list(db.execute(actual_sql("SELECT series,episode,category"),(1,"A"))) == [(10,"3","Drama")]
print("SQLite schema, lookup, lock exclusion, profile and source isolation, chart ranking, next episode and rollback passed")

manifest=ET.parse("app/src/main/AndroidManifest.xml")
ns="{http://schemas.android.com/apk/res/android}"
for elem in manifest.findall(".//activity")+manifest.findall(".//service")+manifest.findall(".//receiver"):
    name=elem.get(ns+"name")
    if name.startswith("."): name="com.mizan.launcher"+name
    path=pathlib.Path("app/src/main/java")/name.split("$",1)[0].replace(".","/")
    assert path.with_suffix(".kt").exists() or path.with_suffix(".java").exists(), name
assert "com.haythem.tvtracker" not in pathlib.Path("app/src/main/AndroidManifest.xml").read_text()
for file in pathlib.Path("app/src/main/res").rglob("*.xml"): ET.parse(file)
print("Android component registrations and resource XML passed")
def excluded_paths(xml_file, sections):
    doc = ET.parse(xml_file).getroot()
    scopes = [doc] if sections is None else [doc.find(section) for section in sections]
    return {(e.get("domain"), e.get("path")) for scope in scopes for e in scope.findall("exclude")}
credential_excludes = {("sharedpref","mizan_launcher.xml"),("sharedpref","keys.xml"),("sharedpref","remote_key.xml"),
                       ("database","iptv-library.db"),("database","iptv-profiles.db")}
launcher_app = manifest.getroot().find("application")
assert launcher_app.get(ns+"fullBackupContent") == "@xml/backup_rules"
assert launcher_app.get(ns+"dataExtractionRules") == "@xml/data_extraction_rules"
assert credential_excludes <= excluded_paths("app/src/main/res/xml/backup_rules.xml", None), "pre-31 backup rules miss a credential store"
for section in ["cloud-backup","device-transfer"]:
    assert credential_excludes <= excluded_paths("app/src/main/res/xml/data_extraction_rules.xml", [section]), section
phone_app = ET.parse("phone-remote/app/src/main/AndroidManifest.xml").getroot().find("application")
assert phone_app.get(ns+"allowBackup") == "false"
assert phone_app.get(ns+"fullBackupContent") == "@xml/backup_rules"
assert phone_app.get(ns+"dataExtractionRules") == "@xml/data_extraction_rules"
assert {("sharedpref","sreeb_remote.xml")} <= excluded_paths(
    "phone-remote/app/src/main/res/xml/backup_rules.xml", None)
assert {("sharedpref","sreeb_remote.xml")} <= excluded_paths(
    "phone-remote/app/src/main/res/xml/data_extraction_rules.xml", ["device-transfer"])
print("Backup rules exclude credential stores passed")
if shutil.which("ffmpeg"):
    for fixture in ["movie.mp4","live.m3u8","show.mpd"]:
        subprocess.run(["ffmpeg","-nostdin","-v","error","-i",str(root/"app/src/androidTest/assets/media"/fixture),
                        "-t","3","-f","null","-"],check=True)
    print("MP4, HLS and DASH fixtures decoded with FFmpeg")
