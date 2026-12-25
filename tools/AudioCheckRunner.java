public final class AudioCheckRunner {
 public static void main(String[] args)throws Exception {
  ChatRendererCheck.main(new String[0]);
  xyz.w4ve.wavemotes.client.WaveMotesConfig.get().musicHudHintShown=true;
  Class.forName(args[0]).getMethod("main",String[].class).invoke(null,(Object)java.util.Arrays.copyOfRange(args,1,args.length));
 }
}
