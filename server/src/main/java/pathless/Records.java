package pathless;

import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
interface Records {
    @Select("SELECT body::text FROM workbench_record WHERE kind = #{kind} AND id = #{id}")
    String get(String kind, String id);

    @Select("SELECT body::text FROM workbench_record WHERE kind = #{kind} ORDER BY id")
    List<String> list(String kind);

    @Select("""
        SELECT body::text FROM workbench_record
        WHERE (kind = 'worksheet' AND id = #{id})
           OR (kind = 'generated-resource' AND starts_with(id, concat(#{id}, ':')))
        """)
    List<String> taskResources(String id);

    @Select("SELECT body::text FROM workbench_record WHERE kind = 'system' AND id = 'write-lock' FOR UPDATE")
    String lock();

    @Insert("""
        INSERT INTO workbench_record(kind, id, body) VALUES (#{kind}, #{id}, CAST(#{body} AS jsonb))
        ON CONFLICT (kind, id) DO UPDATE SET body = EXCLUDED.body
        """)
    void put(String kind, String id, String body);
}
