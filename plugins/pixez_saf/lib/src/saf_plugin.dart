import 'dart:io';

import 'package:file_picker/file_picker.dart';
import 'package:flutter/services.dart';

import 'messages.g.dart';

class SAFPlugin {
  static final _api = SafApi();

  /// 直寫固定目錄用的通道（不走 SAF 選擇器）。
  static const MethodChannel _extraChannel = MethodChannel(
    'com.perol.pixez/saf_extra',
  );

  static Future<String?> createFile(String name, String type) =>
      _api.createFile(name, type);

  static Future<void> writeUri(String uri, Uint8List data) =>
      _api.writeUri(uri, data);

  /// 直接把資料寫進「文件」(Documents) 目錄裡的固定子資料夾，不彈任何選擇器。
  ///
  /// [dir] 是 Documents 底下的資料夾名稱（例如 `PixEz`），
  /// [name] 是檔名，回傳寫入後的可讀路徑。
  /// Android 10+ 走 MediaStore，不需要儲存權限。
  static Future<String?> saveToDocuments(
    String dir,
    String name,
    Uint8List data, {
    String mime = 'text/plain',
  }) async {
    if (!Platform.isAndroid) return null;
    return _extraChannel.invokeMethod<String>('saveToDocuments', {
      'dir': dir,
      'name': name,
      'mime': mime,
      'data': data,
    });
  }

  static Future<Uint8List?> openFile() async {
    if (Platform.isIOS) {
      try {
        final result = await FilePicker.pickFile();
        return await result!.readAsBytes();
      } catch (e) {}
      return null;
    }
    return _api.openFile('application/json');
  }
}
