-keep class org.apache.ftpserver.FtpServerFactory { *; }
-keep class org.apache.ftpserver.DataConnectionConfigurationFactory { *; }
-keep class org.apache.ftpserver.listener.ListenerFactory { *; }
-keep class org.apache.ftpserver.usermanager.PropertiesUserManagerFactory { *; }
-keep class org.apache.ftpserver.usermanager.impl.BaseUser { *; }
-keep class org.apache.ftpserver.usermanager.impl.WritePermission { *; }
# Apache MINA locates these NIO processor constructors through reflection.
-keepclassmembers class org.apache.mina.transport.socket.nio.NioProcessor {
    public <init>(java.util.concurrent.Executor);
    public <init>(java.util.concurrent.Executor, java.nio.channels.spi.SelectorProvider);
}
-keep class org.slf4j.impl.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod
