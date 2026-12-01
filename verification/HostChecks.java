import com.mizan.launcher.core.PlaylistMedia;
import com.mizan.launcher.core.SettingsDpad;
import java.nio.file.*;
import java.util.*;
import javax.tools.*;
import com.sun.source.util.JavacTask;

public final class HostChecks {
    private static int count;
    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
        count++;
    }
    public static void main(String[] args) throws Exception {
        var dirs = SettingsDpad.Direction.values();
        var cats = List.of("Appearance","IPTV","Town");
        var controls = List.of("Source","Refresh","Clear");
        for (boolean narrow : List.of(true,false)) {
            for (int index=0; index<cats.size(); index++) {
                String cat = cats.get(index);
                var enter = narrow ? SettingsDpad.Direction.DOWN : SettingsDpad.Direction.RIGHT;
                var back = narrow ? SettingsDpad.Direction.UP : SettingsDpad.Direction.LEFT;
                equal("Refresh", SettingsDpad.target(enter,narrow,cat,"Search",cats,cat,controls,"Refresh"));
                equal(cat,SettingsDpad.target(back,narrow,"Source","Search",cats,cat,controls,"Source"));
                equal(cat,SettingsDpad.target(SettingsDpad.Direction.DOWN,narrow,"Search","Search",cats,cat,controls,"Source"));
                for (String control:controls) for(var dir:dirs) {
                    String target=SettingsDpad.target(dir,narrow,control,"Search",cats,cat,controls,"Refresh");
                    equal(true,controls.contains(target) || cats.contains(target));
                }
            }
        }
        equal("Search",SettingsDpad.target(SettingsDpad.Direction.UP,false,"Appearance","Search",cats,"Appearance",controls,"Source"));
        equal("Town",SettingsDpad.target(SettingsDpad.Direction.RIGHT,true,"IPTV","Search",cats,"IPTV",controls,"Source"));
        equal("live",PlaylistMedia.classify("Film News","News","https://sample.invalid/live/1.m3u8").kind);
        equal("vod",PlaylistMedia.classify("The Last Bus","Movies","https://sample.invalid/stream/8").kind);
        equal("vod",PlaylistMedia.classify("فيلم","أفلام","https://sample.invalid/stream/8").kind);
        equal("vod",PlaylistMedia.classify("Film","Mixed","https://sample.invalid/movie/7.mkv?token=x").kind);
        var ep=PlaylistMedia.classify("River Road S02E03 – The Pier","Drama","https://sample.invalid/channel/8");
        equal("episode",ep.kind); equal("River Road",ep.show); equal(2,ep.season); equal(3,ep.episode);
        equal(12,PlaylistMedia.classify("River Road 1x12","TV","https://sample.invalid/s/9").episode);
        equal("live",PlaylistMedia.classify("River Road S02E03","News","https://sample.invalid/live/9").kind);
        equal("episode",PlaylistMedia.classify("Episode","Mixed","https://sample.invalid/series/9").kind);
        equal(PlaylistMedia.id("film"), PlaylistMedia.id("film"));
        equal(false, PlaylistMedia.id("film") == PlaylistMedia.id("show"));
        var compiler=ToolProvider.getSystemJavaCompiler();
        var errors=new DiagnosticCollector<JavaFileObject>();
        try(var files=compiler.getStandardFileManager(errors,null,null);var paths=Files.walk(Path.of("app/src/main/java"))) {
            var sources=paths.filter(p->p.toString().endsWith(".java")).toList();
            var task=(JavacTask)compiler.getTask(null,files,errors,List.of("-proc:none","-source","17","-target","17","-Xlint:-options"),null,files.getJavaFileObjectsFromPaths(sources));
            task.parse();
            for(var d:errors.getDiagnostics()) if(d.getKind()==Diagnostic.Kind.ERROR) throw new AssertionError(d.toString());
            System.out.println(sources.size()+" Android Java sources parsed");
        }
        System.out.println(count+" focus and playlist assertions passed");
    }
}
