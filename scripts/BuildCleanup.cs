using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Runtime.InteropServices.ComTypes;
using System.Threading;

public static class BuildCleanup
{
    // Do a complete validation pass before mutation. Never descend through links.
    public static long Walk(FileSystemInfo item, bool apply)
    {
        item.Refresh();
        if ((item.Attributes & FileAttributes.ReparsePoint) != 0)
            throw new IOException("Missing path or link: " + item.FullName);
        long bytes = 0;
        if (item is DirectoryInfo directory)
        {
            foreach (var child in directory.EnumerateFileSystemInfos())
                bytes += Walk(child, apply);
        }
        else bytes = ((FileInfo)item).Length;
        if (!apply) return bytes;

        for (int attempt = 0; ; attempt++)
        {
            try { item.Delete(); break; } // Non-recursive, so unexpected new entries stop cleanup.
            catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException)
            {
                if (attempt == 3)
                    throw new IOException(item.FullName + " | " + ex.Message +
                        " | Lock owners: " + Owners(item.FullName), ex);
                Thread.Sleep(500 << attempt);
            }
        }
        return bytes;
    }

    // Windows Restart Manager only queries owners. No process is stopped.
    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    struct Owner
    {
        public uint pid;
        public FILETIME started;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst=256)] public string app;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst=64)] public string service;
        public uint type, status, session;
        public int restartable;
    }
    [DllImport("rstrtmgr.dll", CharSet=CharSet.Unicode)]
    static extern int RmStartSession(out uint id, uint flags, [Out] System.Text.StringBuilder key);
    [DllImport("rstrtmgr.dll", CharSet=CharSet.Unicode)]
    static extern int RmRegisterResources(uint id, uint count, string[] paths,
        uint apps, IntPtr processes, uint services, IntPtr names);
    [DllImport("rstrtmgr.dll")]
    static extern int RmGetList(uint id, out uint needed, ref uint count,
        [In, Out] Owner[] owners, ref uint reasons);
    [DllImport("rstrtmgr.dll")]
    static extern int RmEndSession(uint id);

    static string Owners(string file)
    {
        const string unknown = "unknown";
        if (!OperatingSystem.IsWindows() ||
            RmStartSession(out uint id, 0, new System.Text.StringBuilder(33)) != 0) return unknown;
        try
        {
            if (RmRegisterResources(id, 1, new[]{file}, 0, IntPtr.Zero, 0, IntPtr.Zero) != 0)
                return unknown;
            uint count = 32, reasons = 0;
            var owners = new Owner[count];
            if (RmGetList(id, out _, ref count, owners, ref reasons) != 0 || count == 0)
                return unknown;
            Array.Resize(ref owners, (int)count);
            return string.Join(", ", Array.ConvertAll(owners, o => o.app + " PID " + o.pid));
        }
        catch (Exception) { return unknown; }
        finally { RmEndSession(id); }
    }
}
