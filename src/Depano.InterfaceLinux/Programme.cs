using Avalonia;

namespace Depano.Interface;

internal static class Programme
{
    [STAThread]
    private static int Main(string[] arguments)
    {
        if (arguments is ["--version"])
        {
            Console.WriteLine(typeof(Programme).Assembly.GetName().Version!.ToString(3));
            return 0;
        }
        return AppBuilder.Configure<App>().UsePlatformDetect().StartWithClassicDesktopLifetime(arguments);
    }
}
