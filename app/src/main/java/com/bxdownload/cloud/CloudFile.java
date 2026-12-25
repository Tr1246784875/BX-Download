package com.bxdownload.cloud;

/** 网盘里的一个条目（文件或文件夹）。 */
public class CloudFile {
    /** 目录定位用的 id：夸克/UC 是 fid，百度是完整路径（如 /电影/a.mp4）。 */
    public String id = "";
    /** 文件夹里进入下一层时用（默认等于 id）。 */
    public String name = "";
    public boolean dir = false;
    public long size = 0;
    /** 修改时间（毫秒），未知为 0。 */
    public long modified = 0;
    /** 百度专用：fs_id。 */
    public long fsid = 0;
}