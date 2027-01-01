package block.resolver;

public class ReflectionTarget {

    public String key;

    public String className;
    public String memberName;

    public String returnType;
    public String[] parameterTypes;
    public Boolean isStatic;
    public TargetType type;

    public ReflectionTarget(
        String key,
        TargetType type,
        String className,
        String memberName) {

        this.key = key;
        this.type = type;
        this.className = className;
        this.memberName = memberName;
    }

    @Override
    public String toString() {
        return key
            + " -> "
            + className
            + (memberName == null
                ? ""
                : "." + memberName);
    }
}
