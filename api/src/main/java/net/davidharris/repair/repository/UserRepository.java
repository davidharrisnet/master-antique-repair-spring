package net.davidharris.repair.repository;

import java.util.List;
import java.util.Optional;
import net.davidharris.repair.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Legacy UserRepository (existsActiveByName arrives with AccountService, which waits for the security stage). */
public interface UserRepository extends JpaRepository<User, Integer> {
    @Query("select e from Employee e where e.deletedAt is null")
    List<Employee> getActiveEmployees();

    @Query("select c from Customer c where c.id = :id")
    Optional<Customer> getCustomerById(@Param("id") int id);

    @Query("select e from Employee e where e.id = :id")
    Optional<Employee> getEmployeeById(@Param("id") int id);

    @Query("select m from Manager m where m.id = :id")
    Optional<Manager> getManagerById(@Param("id") int id);

    @Query("select c from Customer c where c.deletedAt is null order by c.userName")
    List<Customer> getActiveCustomers();

    @Query("select e from Employee e where e.deletedAt is null order by e.userName")
    List<Employee> getActiveEmployeesOrderedByName();

    @Query("select c from Customer c order by c.id")
    List<Customer> getAllCustomersOrderedById();

    @Query("select e from Employee e order by e.id")
    List<Employee> getAllEmployeesOrderedById();
}
