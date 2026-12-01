package io.github.rs0325.ashenfrontier.world;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Array;
import java.lang.reflect.Modifier;
import java.util.*;

/** 制作時だけ使う直接保持量計測。配布jar/通常GameTestには含めない。 */
public final class WaterMemory {
    public static void premain(String args,Instrumentation instrumentation) {
        System.getProperties().put("ashen.water.instrumentation",instrumentation);
    }
    static long retained(Object root, Object... shared) throws IllegalAccessException {
        Object value=System.getProperties().get("ashen.water.instrumentation");
        if(!(value instanceof Instrumentation instrumentation))throw new IllegalStateException("保持量計測agentがありません");
        // ModLauncherの名前付きモジュールへ、計測に必要なJDK内部の参照だけを開く。
        var target=WaterMemory.class.getModule();
        instrumentation.redefineModule(Object.class.getModule(),Set.of(),Map.of(),
                Map.of("java.util",Set.of(target),"java.lang",Set.of(target),"java.math",Set.of(target),"java.util.concurrent",Set.of(target)),Set.of(),Map.of());
        var seen=Collections.newSetFromMap(new IdentityHashMap<>());
        seen.addAll(Arrays.asList(shared));
        var pending=new ArrayDeque<Object>();pending.add(root);long bytes=0;
        while(!pending.isEmpty()) {
            var object=pending.removeFirst();if(!seen.add(object))continue;
            bytes+=instrumentation.getObjectSize(object);
            Class<?> type=object.getClass();
            if(type.isArray()) {
                if(!type.getComponentType().isPrimitive())for(int i=0;i<Array.getLength(object);i++) {
                    Object child=Array.get(object,i);if(child!=null)pending.add(child);
                }
                continue;
            }
            if(object instanceof Class<?> || object instanceof ClassLoader)continue;
            for(Class<?> c=type;c!=null;c=c.getSuperclass())for(var field:c.getDeclaredFields()) {
                if(Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive())continue;
                if(!field.trySetAccessible())throw new IllegalStateException("保持量を検査できないフィールド: "+field);
                Object child=field.get(object);if(child!=null)pending.add(child);
            }
        }
        return bytes;
    }
}
