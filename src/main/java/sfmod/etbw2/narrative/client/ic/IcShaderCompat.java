package sfmod.etbw2.narrative.client.ic;

import java.lang.ClassValue;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Optional;

/**
 * 2.8.9：Iris 光影反射工具（移植自 ImmersiveCinematics 0.4.0 的 ShaderCompat 精简版）。
 *
 * <p>纯反射、零编译期依赖——本模组 compileOnly 不引入 Iris/Oculus，
 * 运行时在光影环境下通过双包名（net.irisshaders.iris / net.coderbot.iris）解析类。
 * 所有读取失败一律返回 null / 吞掉，保证无光影或 Iris 版本差异时绝不崩。</p>
 */
final class IcShaderCompat {
    private static final Class<?> IRIS = irisClass("Iris");
    private static final ClassValue<Members> MEMBERS = new ClassValue<>() {
        @Override
        protected Members computeValue(Class<?> type) {
            return new Members(type);
        }
    };

    private IcShaderCompat() {
    }

    /** Iris 是否在场（manager 类可解析）。 */
    static boolean isPresent() {
        return IRIS != null;
    }

    /** 取 Iris.getPipelineManager() 单例；非光影或类缺失时 null。 */
    static Object manager() {
        return invokeStatic(IRIS, "getPipelineManager");
    }

    static Class<?> irisClass(String name) {
        for (String prefix : new String[]{"net.irisshaders.iris.", "net.coderbot.iris."}) {
            try {
                return Class.forName(prefix + name, false, IcShaderCompat.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError ignored) {
            }
        }
        return null;
    }

    static int intValue(Object value) {
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    static Object field(Object owner, String name) {
        return owner == null ? null : read(member(owner.getClass(), name), owner);
    }

    static Object staticField(Class<?> owner, String name) {
        return read(member(owner, name), null);
    }

    static Field member(Class<?> type, String name) {
        if (type == null) {
            return null;
        }
        Members m = MEMBERS.get(type);
        return m.fields.computeIfAbsent(name, m::findField).orElse(null);
    }

    static Object read(Field field, Object owner) {
        if (field != null && (owner != null || Modifier.isStatic(field.getModifiers()))) {
            try {
                return field.get(owner);
            } catch (IllegalAccessException | IllegalArgumentException ignored) {
            }
        }
        return null;
    }

    static void write(Field field, Object owner, Object value) {
        if (field != null && (owner != null || Modifier.isStatic(field.getModifiers()))) {
            try {
                field.set(owner, value);
            } catch (IllegalAccessException | IllegalArgumentException ignored) {
            }
        }
    }

    static Object invoke(Object owner, String name) {
        return owner == null ? null : invoke(owner.getClass(), owner, name);
    }

    static Object invokeStatic(Class<?> owner, String name) {
        return invoke(owner, null, name);
    }

    private static Object invoke(Class<?> type, Object owner, String name) {
        if (type == null) {
            return null;
        }
        Members m = MEMBERS.get(type);
        Method method = m.methods.computeIfAbsent(name, m::findMethod).orElse(null);
        if (method != null && (owner != null || Modifier.isStatic(method.getModifiers()))) {
            try {
                return method.invoke(owner);
            } catch (InvocationTargetException e) {
                // 光影钩子失败一律吞掉，不影响渲染
            } catch (IllegalAccessException | IllegalArgumentException | LinkageError ignored) {
            }
        }
        return null;
    }

    /** 给可选返回值做 Optional 解包（部分 Iris 版本 getClearColor 返回 Optional）。 */
    static Object unwrap(Object value) {
        return value instanceof Optional<?> opt ? opt.orElse(null) : value;
    }

    private static final class Members {
        final Class<?> owner;
        final java.util.Map<String, Optional<Field>> fields = new java.util.concurrent.ConcurrentHashMap<>();
        final java.util.Map<String, Optional<Method>> methods = new java.util.concurrent.ConcurrentHashMap<>();

        Members(Class<?> owner) {
            this.owner = owner;
        }

        Optional<Field> findField(String name) {
            for (Class<?> t = owner; t != null; t = t.getSuperclass()) {
                try {
                    Field f = t.getDeclaredField(name);
                    return f.trySetAccessible() ? Optional.of(f) : Optional.empty();
                } catch (NoSuchFieldException ignored) {
                } catch (LinkageError | SecurityException e) {
                    break;
                }
            }
            return Optional.empty();
        }

        Optional<Method> findMethod(String name) {
            try {
                return Optional.of(owner.getMethod(name));
            } catch (LinkageError | NoSuchMethodException | SecurityException ignored) {
                return Optional.empty();
            }
        }
    }
}
