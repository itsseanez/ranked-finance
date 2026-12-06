package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, CategoryRepository.class, StarterData.class})
class CategoryRepositoryTest {

    @Autowired CategoryRepository categories;
    @Autowired StarterData starterData;

    @BeforeEach
    void load() {
        starterData.load();
    }

    @Test
    void uncategorizedExists() {
        Category uncategorized = categories.uncategorized();
        assertThat(uncategorized.key()).isEqualTo("uncategorized");
        assertThat(uncategorized.kind()).isEqualTo(CategoryKind.SPENDING);
        assertThat(categories.findAll()).contains(uncategorized);
    }
}
