package cn.kycraft.lattice.utils.glob;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** A node in the prefix tree used by {@link GlobMatcher}. */
public class GlobTreeNode {
    /** Child nodes indexed by literal or wildcard segment. */
    protected HashMap<String, GlobTreeNode> children = new HashMap<>();

    /** Whether this node completes a pattern. */
    protected boolean isTerminator = false;

    /** Creates an empty pattern-tree node. */
    public GlobTreeNode() {}

    /**
     * Returns the child for {@code key}, creating it when needed.
     *
     * @param key literal or wildcard pattern segment
     * @return the existing or newly created child
     */
    public GlobTreeNode getOrCreateChildren(String key) {
        if (!children.containsKey(key)) {
            children.put(key, new GlobTreeNode());
        }
        return children.get(key);
    }

    /**
     * Returns nodes that can consume {@code original}.
     *
     * @param original path segment being matched
     * @return literal and wildcard-compatible child nodes
     */
    public List<GlobTreeNode> test(String original){
        ArrayList<GlobTreeNode> result = new ArrayList<>();
        if(children.containsKey(original)){
            result.add(children.get(original));
        }
        if(children.containsKey("*")){
            result.add(children.get("*"));
        }
        if(children.containsKey("**")){
            result.add(children.get("**"));
            result.add(this);
        }
        return result;
    }

    /** Marks this node as the end of a pattern. */
    public void setTerminator(){
        isTerminator = true;
    }

    /**
     * Reports whether this node ends a pattern.
     *
     * @return {@code true} when this node is terminal
     */
    public boolean isTerminator(){
        return isTerminator;
    }
}
