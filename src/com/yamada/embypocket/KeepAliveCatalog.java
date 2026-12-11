package com.yamada.embypocket;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Resolves the next configured item using the server's Movie/Episode inventory only. */
final class KeepAliveCatalog {
    private KeepAliveCatalog() {}

    static String firstOrNext(Server server, KeepAliveJobs.Config config) {
        if (server == null || config == null || config.itemId == null || config.itemId.isEmpty()) return "";
        String type = config.itemType;
        if (type.isEmpty()) {
            JSONObject detail = EmbyApi.itemDetail(server, config.itemId);
            JSONObject item = detail == null ? null : detail.optJSONObject("json");
            type = item == null ? "" : item.optString("Type", "");
        }
        if ("Series".equals(type)) return seriesNext(server, config);
        if (!KeepAliveCalendar.playableType(type)) return "";
        String cursor=config.cursorItemId==null?"":config.cursorItemId;
        if(cursor.isEmpty()&&hasPlayableSource(server,config.itemId))return config.itemId;
        ArrayList<KeepAliveCalendar.Entry> entries = new ArrayList<>();
        for(int offset=0;offset<100_000;offset+=500){
            JSONObject response = EmbyApi.items(server, null, "Movie,Episode", 500, offset,
                    "SortName,Id", null, "Type,IndexNumber,ParentIndexNumber", true, "Ascending");
            JSONArray rows = rows(response);
            if(rows==null||rows.length()==0)break;
            for (int i=0;i<rows.length();i++) {
                JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                entries.add(new KeepAliveCalendar.Entry(row.optString("Id",""),row.optString("Type",""),
                        row.optInt("ParentIndexNumber",-1),row.optInt("IndexNumber",-1)));
            }
            if(rows.length()<500)break;
        }
        KeepAliveCalendar.Entry next=KeepAliveCalendar.nextDifferent(entries,cursor);
        if(next==null)return "";
        String first=next.id;
        for(int attempt=0;attempt<entries.size();attempt++){
            if(hasPlayableSource(server,next.id))return next.id;
            next=KeepAliveCalendar.nextDifferent(entries,next.id);
            if(next==null||next.id.equals(first))break;
        }
        return "";
    }

    private static String seriesNext(Server server, KeepAliveJobs.Config config) {
        ArrayList<KeepAliveCalendar.Entry> entries=new ArrayList<>();
        final int pageSize=200;
        for(int offset=0;offset<100_000;offset+=pageSize){
            JSONObject response=EmbyApi.items(server,config.itemId,"Episode",pageSize,offset,
                    "ParentIndexNumber,IndexNumber,Id",null,
                    "Type,SeriesId,ParentIndexNumber,IndexNumber",true,"Ascending");
            JSONArray rows=rows(response);
            if(rows==null||rows.length()==0)break;
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                if(!"Episode".equals(row.optString("Type","Episode")))continue;
                entries.add(new KeepAliveCalendar.Entry(row.optString("Id",""),"Episode",
                        row.optInt("ParentIndexNumber",-1),row.optInt("IndexNumber",-1)));
            }
            if(rows.length()<pageSize)break;
        }
        KeepAliveCalendar.Entry next=KeepAliveCalendar.nextEpisode(entries,config.cursorItemId);
        if(next==null)return "";
        String first=next.id;
        for(int attempt=0;attempt<entries.size();attempt++){
            if(hasPlayableSource(server,next.id))return next.id;
            next=KeepAliveCalendar.nextEpisode(entries,next.id);
            if(next==null||next.id.equals(first))break;
        }
        return "";
    }
    private static boolean hasPlayableSource(Server server,String itemId){
        return hasPlayableSource(EmbyApi.itemDetail(server,itemId));
    }
    static boolean hasPlayableSource(JSONObject detail){
        if(detail==null||!detail.optBoolean("ok",false))return false;
        JSONObject item=detail.optJSONObject("json");
        if(item==null)return false;
        JSONArray sources=item.optJSONArray("MediaSources");
        if(sources!=null&&sources.length()>0){
            for(int i=0;i<sources.length();i++){
                JSONObject source=sources.optJSONObject(i);if(source==null)continue;
                if(!source.optString("DirectStreamUrl","").isEmpty()
                        ||!source.optString("TranscodingUrl","").isEmpty()
                        ||!source.optString("Container","").isEmpty())return true;
            }
        }
        return !item.optString("Container","").isEmpty()&&!item.optString("Path","").isEmpty();
    }
    private static JSONArray rows(JSONObject response){
        JSONObject json=response==null?null:response.optJSONObject("json");
        return json==null?null:json.optJSONArray("Items");
    }
}
