# 音频标签读取

Codex，2026-11-18。持久源码，保留。

`parseAudioTags(ByteArray)` 只解析有界文件头，不解码音频、不改写文件。它返回标准元数据、内嵌图片/歌词与 `isPartial`，供 WebDAV 读取器逐段取头部并缓存。

支持 MP3 ID3v2.2/2.3/2.4、FLAC Vorbis/Picture/StreamInfo、Ogg Vorbis/Opus 评论、WAV INFO/ID3，以及给定前缀中已经存在的 MP4 ilst。MP4 `moov` 位于文件末尾时，需要调用层另行取数据；本解析器不自行发网络请求。

最大输入 4MiB、单张图片 3MiB、文字 256KiB、字段 4096 项；损坏或截断不抛给界面，标记 `isPartial`。`163key` 供应商元数据不当作歌词，单独作为 `neteaseComment` 交给上层经过验证的处理器；不解密加密音频。

协议依据：[ID3v2.3](https://id3.org/id3v2.3.0)、[ID3v2.4](https://id3.org/id3v2.4.0-frames)、[FLAC](https://xiph.org/flac/format.html)、[VorbisComment 图片字段](https://wiki.xiph.org/VorbisComment)。
