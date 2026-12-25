import com.mojang.blaze3d.platform.NativeImage;
import xyz.w4ve.wavemotes.client.media.MediaDecoder;
import xyz.w4ve.wavemotes.client.upload.ScreenshotEditorScreen;
import java.nio.file.*;
import java.lang.reflect.*;
public final class ImageCropCheck {
 static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);}
 static void field(Object target,String name,Object value)throws Exception{var f=target.getClass().getDeclaredField(name);f.setAccessible(true);f.set(target,value);}
 public static void main(String[] args)throws Exception{
  ChatRendererCheck.main(new String[0]);
  var unsafeField=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");unsafeField.setAccessible(true);var unsafe=(sun.misc.Unsafe)unsafeField.get(null);
  var editor=(ScreenshotEditorScreen)unsafe.allocateInstance(ScreenshotEditorScreen.class);
  try(var source=new NativeImage(6,4,false)){
   for(int y=0;y<4;y++)for(int x=0;x<6;x++)source.setPixelRGBA(x,y,0xff000000|(x+10*y));
   field(editor,"image",source);field(editor,"cropStartX",2);field(editor,"cropStartY",1);field(editor,"cropEndX",4);field(editor,"cropEndY",2);
   var snapshot=ScreenshotEditorScreen.class.getDeclaredMethod("snapshot");snapshot.setAccessible(true);
   try(var crop=(NativeImage)snapshot.invoke(editor)){
    require(crop.getWidth()==3&&crop.getHeight()==2,"exact inclusive crop size");
    for(int y=0;y<2;y++)for(int x=0;x<3;x++)require(crop.getPixelRGBA(x,y)==source.getPixelRGBA(x+2,y+1),"exact crop pixel without resampling");
   }
   field(editor,"cropStartX",5);field(editor,"cropStartY",3);field(editor,"cropEndX",5);field(editor,"cropEndY",3);
   try(var crop=(NativeImage)snapshot.invoke(editor)){require(crop.getWidth()==1&&crop.getHeight()==1&&crop.getPixelRGBA(0,0)==source.getPixelRGBA(5,3),"one pixel corner crop");}
  }
  try(var original=new NativeImage(2,1,false)){
   original.setPixelRGBA(0,0,0xffffffff);original.setPixelRGBA(1,0,0);var png=original.asByteArray();
   try(var decoded=MediaDecoder.decode(png,1,1,1)){int pixel=decoded.atlas().getPixelRGBA(0,0);require((pixel&0xffffff)==0xffffff,"transparent edge retains white RGB");require((pixel>>>24)==127,"alpha averaged independently");}
  }
  try(var original=new NativeImage(100,100,false);var decoded=MediaDecoder.decode(original.asByteArray(),8192,1,0.001)){require(decoded.frameWidth()*decoded.frameHeight()<=1000,"static image honors memory budget");}
  System.out.println("PASS: exact pixels, one-pixel crop, transparent edges, image memory budget");
 }
}
