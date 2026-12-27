# How many Zev Voice windows a person can see. A process's MainWindowHandle also counts an empty helper window.
Add-Type @'
using System; using System.Runtime.InteropServices; using System.Text;
public static class Seen {
  delegate bool Each(IntPtr w, IntPtr x);
  [StructLayout(LayoutKind.Sequential)] struct Rect { public int L, T, R, B; }
  [DllImport("user32.dll")] static extern bool EnumWindows(Each f, IntPtr x);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr w);
  [DllImport("user32.dll")] static extern bool GetWindowRect(IntPtr w, out Rect r);
  [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetWindowText(IntPtr w, StringBuilder s, int n);
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr w, out uint p);
  // Every window of one program, seen or not: its name, size, and whether it is on the screen.
  public static string All(int process) {
    var all = new StringBuilder();
    EnumWindows((w, x) => {
      uint p; GetWindowThreadProcessId(w, out p); if (p != process) return true;
      var name = new StringBuilder(64); Rect r; GetWindowText(w, name, 64); GetWindowRect(w, out r);
      all.Append("[" + name + " " + (r.R - r.L) + "x" + (r.B - r.T) + (IsWindowVisible(w) ? " seen" : " hidden") + "] ");
      return true;
    }, IntPtr.Zero);
    return all.ToString();
  }
  public static int Count() {
    int n = 0;
    EnumWindows((w, x) => {
      var name = new StringBuilder(64); Rect r; GetWindowText(w, name, 64);
      if (IsWindowVisible(w) && name.ToString() == "Zev Voice" && GetWindowRect(w, out r) && r.R - r.L > 200 && r.B - r.T > 60) n++;
      return true;
    }, IntPtr.Zero);
    return n;
  }
}
'@
