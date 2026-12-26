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
